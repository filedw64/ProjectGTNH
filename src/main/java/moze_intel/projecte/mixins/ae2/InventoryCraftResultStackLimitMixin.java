package moze_intel.projecte.mixins.ae2;

import net.minecraft.inventory.InventoryCraftResult;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeInfiniStackCompat;

/**
 * <b>把「合成结果槽」的「一格能放多少」夹回 64。</b>
 *
 * <p><b>它修的是什么。</b>NEI 取产物走 {@code FastTransferManager.retrieveItem} → {@code moveOneItem} 的三次
 * {@code clickSlot}（拿起 / 右键放 1 / 余量放回），失败落在 {@code Container.slotClick} 的余量算术里。而
 * {@code slotClick} 判「放得下吗」读的是 {@code slot.getSlotStackLimit()}，它直接
 * {@code return inventory.getInventoryStackLimit()}。InfiniStack 用
 * {@code @Mixin(InventoryCraftResult.class)} 把 {@code func_70297_j_}
 * （{@code IInventory.getInventoryStackLimit}）覆写成 {@code Configurables.maxStackSize}（默认 1e9），而原版
 * 那个方法体是 {@code bipush 64} —— 于是<b>结果槽的上限变成十亿</b>，一次只该取一两件的产物，余量算术全错。</p>
 *
 * <p><b>与 {@link InventoryCraftingStackLimitMixin} 的关系。</b>那个夹的是<b>合成矩阵</b>（九个输入格），
 * 本类夹的是<b>结果槽</b>（产物那一格）。两者是不同的 {@code IInventory} 实现，InfiniStack 各写了一条
 * {@code @Overwrite}，所以必须各夹一处，夹一个治不到另一个。</p>
 *
 * <p><b>为什么只夹结果槽、不夹别处。</b>玩家背包的上限（{@code MixinInventoryPlayer}）与 GT 仓室的
 * （{@code MixinCommonMetaTileEntity}）是玩家真正要的「大堆」容量，动它们会把已经验收的大堆功能打回去。
 * 结果槽不是存储：原版的 64 就是它的语义，夹回去等于恢复原状。</p>
 *
 * <p><b>缺席逐字不变。</b>{@link PeInfiniStackCompat#loaded()} 为假时一行都不执行、返回值一个字节不改；
 * 注入体失败同样不改变返回值（{@link PEDiagnostics} 留痕）。不加 {@code @Overwrite}（工程纪律 = 0）。</p>
 *
 * <p><b>为什么必须 {@code priority = 1500}。</b>InfiniStack 对<b>同一个方法</b>用的是
 * {@code @Overwrite getInventoryStackLimit()}（它的 {@code MixinInventoryCraftResult}，默认 priority 1000）。
 * Mixin 按 priority 从小到大应用，而 {@code @Overwrite} 若<b>后</b>于本注入应用，会把整个方法体连本注入一起换掉
 * —— 那就是「编译通过、构建通过、运行期一行不生效」的静默失效。1500 &gt; 1000 ⇒ 本注入落在它的 overwrite 之后，
 * 加在它写好的方法体上。这条只影响应用顺序，不改变任何语义。</p>
 */
@Mixin(value = InventoryCraftResult.class, priority = 1500)
public class InventoryCraftResultStackLimitMixin {

    /** 原版 {@code InventoryCraftResult.func_70297_j_} 的方法体就是 {@code bipush 64}。 */
    private static final int PE_VANILLA_CRAFT_RESULT_LIMIT = 64;

    @Inject(method = "getInventoryStackLimit", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$clampCraftResult(CallbackInfoReturnable<Integer> cir) {
        try {
            if (!PeInfiniStackCompat.loaded()) return;
            cir.setReturnValue(Integer.valueOf(PE_VANILLA_CRAFT_RESULT_LIMIT));
        } catch (Throwable t) {
            // 不 cancel：出错的唯一安全答案是让 InfiniStack 给的那个值原样出去。
            PEDiagnostics.note("InventoryCraftResultStackLimitMixin.pe$clampCraftResult", t);
        }
    }
}
