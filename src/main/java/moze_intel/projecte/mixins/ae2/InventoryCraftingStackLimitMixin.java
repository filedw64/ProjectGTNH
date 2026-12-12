package moze_intel.projecte.mixins.ae2;

import net.minecraft.inventory.InventoryCrafting;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeInfiniStackCompat;

/**
 * <b>把合成矩阵的「一格能放多少」夹回 64。</b>
 *
 * <p><b>它去掉的是一个已知的放大器，不是修复某个 bug。</b>InfiniStack 用
 * {@code @Mixin(InventoryCrafting.class)} 把 {@code func_70297_j_}（{@code IInventory.getInventoryStackLimit}）
 * 覆写成 {@code Configurables.maxStackSize}（默认 1e9），而原版那个方法体是 {@code bipush 64}。
 * {@code Slot.getSlotStackLimit()} 原样返回它，于是 <b>合成网格每一格的上限变成十亿</b>。</p>
 *
 * <p><b>它影响了什么。</b>{@code Container.slotClick} 里判「放得下吗」的两处夹子都读这个值
 * （{@code min(maxStack, slotLimit − slotSize, …)} 与换物闸门 {@code cursor.stackSize <= slotLimit}）。
 * 上限被放大到十亿之后，本该失败的合并会「成功」，于是光标里的东西可能落不回网格、或落在不该落的位置。</p>
 *
 * <p><b>它不做什么（务必按这个口径读）。</b>按现有证据，<b>本改动不保证</b>能让 Shift+C 合成链恢复，
 * 也解释不了「工具（maxStackSize == 1）反而更严重」那条现象。NEI 的取物守卫
 * {@code FastTransferManager.retrieveItem}（源码 546-560）是
 * {@code stackSize != getSlotStackLimit() && stackSize == getMaxStackSize()}，在 InfiniStack 下
 * <b>两个操作数同时等于 1e9</b>，而 {@code stackSize} 仍是 1~64 —— 第三条恒假、守卫永不通过。
 * 那一条的放大器在<b>物品侧</b>的 {@code getMaxStackSize()}，不在本类，夹回本类的 64 治不到它。</p>
 *
 * <p><b>为什么只夹合成矩阵、不夹别处。</b>玩家背包的上限（{@code MixinInventoryPlayer}）与 GT 仓室的
 * （{@code MixinCommonMetaTileEntity}）是玩家真正要的「大堆」容量，动它们会把已经验收的大堆功能打回去。
 * 合成网格不是存储：原版的 64 就是它的语义，夹回去等于恢复原状。</p>
 *
 * <p><b>缺席逐字不变。</b>{@link PeInfiniStackCompat#loaded()} 为假时一行都不执行、返回值一个字节不改；
 * 注入体失败同样不改变返回值（{@link PEDiagnostics} 留痕）。不加 {@code @Overwrite}（工程纪律 = 0）。</p>
 *
 * <p><b>为什么必须 {@code priority = 1500}。</b>InfiniStack 对<b>同一个方法</b>用的是
 * {@code @Overwrite getInventoryStackLimit()}（它的 {@code MixinInventoryCrafting}，默认 priority 1000）。
 * Mixin 按 priority 从小到大应用，而 {@code @Overwrite} 若<b>后</b>于本注入应用，会把整个方法体连本注入一起换掉
 * —— 那就是「编译通过、构建通过、运行期一行不生效」的静默失效。1500 &gt; 1000 ⇒ 本注入落在它的 overwrite 之后，
 * 加在它写好的方法体上。这条只影响应用顺序，不改变任何语义。</p>
 */
@Mixin(value = InventoryCrafting.class, priority = 1500)
public class InventoryCraftingStackLimitMixin {

    /** 原版 {@code InventoryCrafting.func_70297_j_} 的方法体就是 {@code bipush 64}。 */
    private static final int PE_VANILLA_CRAFTING_LIMIT = 64;

    @Inject(method = "getInventoryStackLimit", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$clampCraftingMatrix(CallbackInfoReturnable<Integer> cir) {
        try {
            if (!PeInfiniStackCompat.loaded()) return;
            cir.setReturnValue(Integer.valueOf(PE_VANILLA_CRAFTING_LIMIT));
        } catch (Throwable t) {
            // 不 cancel：出错的唯一安全答案是让 InfiniStack 给的那个值原样出去。
            PEDiagnostics.note("InventoryCraftingStackLimitMixin.pe$clampCraftingMatrix", t);
        }
    }
}
