package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.science.gtnl.common.machine.multiMachineBase.SteamMultiMachineBase;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchManualInputPort;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * <b>SNL 蒸汽机器看不见本模组方块「人工输入」里的物品：匹配与消耗两条腿一起补。</b>
 *
 * <p><b>为什么现有的 {@code PeGtSteamItemBusesMixin} 救不了它（两重失效，都已核）。</b></p>
 * <ol>
 * <li><b>它 mixin 的是父类。</b>那个类 {@code @Mixin(MTESteamMultiBase.class)}，而 SNL 的
 * {@code SteamMultiMachineBase extends MTESteamMultiBase} <b>覆写了</b> {@code getStoredInputsForColor}
 * （{@code SteamMultiMachineBase.java:712-757}，方法体自成一体、<b>没有 {@code super} 调用</b>），
 * 子类覆写把父类方法整个盖住 —— 注入在 SNL 上根本不执行。</li>
 * <li><b>它的前提也不成立。</b>它先问 {@code pe$hasProjectEBus(mInputBusses)}，而本模组方块的物品端口走
 * {@code HatchRoles.pe$registerPortUnchecked} 的 {@code case INPUT_BUS}：非鸿蒙之眼那支写的是
 * <b>{@code mDualInputHatches}</b>，不是 {@code mInputBusses} —— 前提恒为假。</li>
 * </ol>
 *
 * <p><b>真因（实机 + 源码）。</b>SNL 的物品输入只有两条腿，两条都不认 {@code mDualInputHatches}：</p>
 *
 * <pre>
 * 匹配  SteamMultiMachineBase.getStoredInputsForColor(Optional&lt;Byte&gt;)  :712-757
 *       → 只遍历 mInputBusses(:715) 与 mSteamInputs(:743)
 *       配方检索就吃这个返回值：:1272 replaceRecipeSearchItems(getStoredInputsForColor(...))
 *       ⇒ 方块的矿粉不在返回值里 ⇒ NO_RECIPE（界面显示「未找到可用合成表」）
 * 消耗  SteamMultiMachineBase.depleteInput(ItemStack)                    :616-…
 *       → 只遍历 mSteamInputFluids / mSteamBigInputFluids / mSteamWirelessInputFluids
 *       ⇒ 就算匹配通过了，扣料也扣不到方块上，表现为「跑一 tick 就停」</pre>
 *
 * <p>这与上一轮流体那条（{@link PeGtSteamWaterIntakeMixin}）是同一个形状：匹配看得见、消耗看不见，或者反过来，
 * 都等于「跑不起来」。所以这里两条腿一起补，缺一不算修好。</p>
 *
 * <p><b>取哪张表。</b>用宿主的 {@code mDualInputHatches}：这是 GT 与 SNL 都认的公共字段
 * （{@code SteamMultiMachineBase.java:289/523/1187} 都在用它），里面装的是<b>方块本体</b>，而方块通过
 * {@link MTEHatchProjectEBase#pe$manualInputPortIfAny()} 交出它那 121 格人工输入端口。不去碰
 * {@code mInputBusses}／{@code mSteamInputs}，也不改任何继承 —— 与流体那次选「接管读写」而非「改类型」的理由一致。</p>
 *
 * <p><b>消耗必须是「全有或全无」。</b>先统计够不够；不够就<b>一件都不扣</b>并落回基类。否则会出现
 * 「我们扣了一半 + 基类没扣到 → 返回 false → 机器重试 → 再扣一半」的重复扣料。够了才一次扣完并
 * {@code setReturnValue(true)}，此时基类不会再跑，不存在双扣。</p>
 *
 * <p><b>零影响。</b>宿主是 SNL 的 {@code SteamMultiMachineBase}：非蒸汽机器不加载本 mixin；蒸汽机器上没有本模组方块时，
 * 追加循环遍历到的 {@code mDualInputHatches} 里没有 {@link MTEHatchProjectEBase}，一次 {@code instanceof} 就返回，
 * 返回值与方法行为逐字不变。任何异常都在 {@code catch} 里结束，<b>绝不改变原返回值</b>。</p>
 */
@Mixin(value = SteamMultiMachineBase.class, remap = false)
public abstract class PeGtSteamDualInputMixin {

    /** (i) 匹配：把方块人工输入格里的东西追加进配方检索用的那张表。 */
    @Inject(
        method = "getStoredInputsForColor(Ljava/util/Optional;)Ljava/util/ArrayList;",
        at = @At("RETURN"),
        cancellable = true,
        require = 1)
    private void pe$appendDualInputs(Optional<Byte> color, CallbackInfoReturnable<ArrayList<ItemStack>> cir) {
        try {
            final ArrayList<ItemStack> list = cir.getReturnValue();
            if (list == null) return;
            if (!pe$appendFromDual((IVoidable) (Object) this, list)) return;
            cir.setReturnValue(list);
        } catch (Throwable t) {
            // 读不到最多是机器不跑，绝不能让它连原本能跑的配方也跑不了。
            PEDiagnostics.note("PeGtSteamDualInputMixin.pe$appendDualInputs", t);
        }
    }

    /** (ii) 消耗：先确认总量够，够了才一次扣完；不够就一件不扣、原样落回基类。 */
    @Inject(
        method = "depleteInput(Lnet/minecraft/item/ItemStack;)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$depleteDualInputs(ItemStack probe, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (GTUtility.isStackInvalid(probe) || probe.stackSize <= 0) return;
            if (pe$consumeFromDual((IVoidable) (Object) this, probe)) cir.setReturnValue(Boolean.TRUE);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtSteamDualInputMixin.pe$depleteDualInputs", t);
        }
    }

    /** @return 是否追加了任何东西（没有方块时恒 false，调用方据此保持原返回值不变） */
    private static boolean pe$appendFromDual(IVoidable machine, List<ItemStack> sink) {
        if (!(machine instanceof MTEMultiBlockBase)) return false;
        final List<?> duals = ((MTEMultiBlockBase) machine).mDualInputHatches;
        if (duals == null || duals.isEmpty()) return false;
        boolean appended = false;
        for (int d = 0; d < duals.size(); d++) {
            final MTEHatchManualInputPort port = pe$manualPort(duals.get(d));
            if (port == null) continue;
            final int slots = port.getSizeInventory();
            for (int i = 0; i < slots; i++) {
                final ItemStack stack = port.getStackInSlot(i);
                if (stack != null && stack.stackSize > 0) {
                    sink.add(stack);
                    appended = true;
                }
            }
        }
        return appended;
    }

    /**
     * 从方块的人工输入格里扣掉 {@code probe.stackSize} 件同类物品。<b>全有或全无</b>：先算总量，不够就一件不扣。
     *
     * @return 是否已经完整扣掉（true 时调用方应直接答 {@code true} 并阻止基类再跑）
     */
    private static boolean pe$consumeFromDual(IVoidable machine, ItemStack probe) {
        if (!(machine instanceof MTEMultiBlockBase)) return false;
        final List<?> duals = ((MTEMultiBlockBase) machine).mDualInputHatches;
        if (duals == null || duals.isEmpty()) return false;

        // 第一遍：只清点，不动手。
        int available = 0;
        for (int d = 0; d < duals.size(); d++) {
            final MTEHatchManualInputPort port = pe$manualPort(duals.get(d));
            if (port == null) continue;
            final int slots = port.getSizeInventory();
            for (int i = 0; i < slots; i++) {
                final ItemStack there = port.getStackInSlot(i);
                if (there != null && there.stackSize > 0 && GTUtility.areStacksEqual(there, probe)) {
                    available += there.stackSize;
                }
            }
        }
        if (available < probe.stackSize) return false;

        // 第二遍：够了，实扣。
        int left = probe.stackSize;
        for (int d = 0; d < duals.size() && left > 0; d++) {
            final MTEHatchManualInputPort port = pe$manualPort(duals.get(d));
            if (port == null) continue;
            final int slots = port.getSizeInventory();
            for (int i = 0; i < slots && left > 0; i++) {
                final ItemStack there = port.getStackInSlot(i);
                if (there == null || there.stackSize <= 0) continue;
                if (!GTUtility.areStacksEqual(there, probe)) continue;
                final int take = Math.min(there.stackSize, left);
                left -= take;
                ((IInventory) port).setInventorySlotContents(i,
                    there.stackSize - take <= 0 ? null : GTUtility.copyAmount(there.stackSize - take, there));
            }
            port.markDirty();
        }
        return left <= 0;
    }

    /** 一个方块的 121 格人工输入端口；角色没开或没有端口时答 {@code null}（不在这里建库存）。 */
    private static MTEHatchManualInputPort pe$manualPort(Object dual) {
        if (!(dual instanceof MTEHatchProjectEBase)) return null;
        final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) dual;
        if (!hatch.pe$roleEnabled(HatchRole.MANUAL_INPUT_4X4)) return null;
        return hatch.pe$manualInputPortIfAny();
    }
}
