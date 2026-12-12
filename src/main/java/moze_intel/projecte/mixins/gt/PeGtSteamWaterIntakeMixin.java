package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.science.gtnl.common.machine.multiMachineBase.SteamMultiMachineBase;

import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.MTEHatchManualFluidInputPort;
import moze_intel.projecte.integration.gt.MTEHatchReservoirPort;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * <b>蒸汽族读输入流体时，把「蓄水仓」（{@code HatchRole.WATER_INTAKE}，角色 14）的水补进去。</b>
 *
 * <p><b>机型与读法。</b>被报的机器是 SNL 的 {@code LargeSteamOreWasher}
 * （{@code com.science.gtnl.common.machine.multiblock.steam.LargeSteamOreWasher:42}，{@code extends SteamMultiMachineBase}），
 * 它不覆写任何流体读取，用的是基类那两份：{@code getStoredFluidsForColor(Optional<Byte>)}（{@code :1335}）与
 * {@code getStoredFluids()}（{@code :880}）。两份的实现同一个形状——<b>只遍历 {@code mInputHatches}</b>：</p>
 *
 * <pre>
 * for (MTEHatchInput tHatch : GTUtility.validMTEList(mInputHatches)) {
 *     ... else { FluidStack fillableStack = tHatch.getFillableStack(); if (fillableStack != null) rList.add(...); }</pre>
 *
 * <p><b>与 GT++ 的差别是这条 bug 的来处。</b>GT++ 的 {@code MTESteamMultiBase.getStoredFluidsForColor}
 * （{@code :285}）遍历的是 <b>{@code mSteamInputFluids}</b>（{@code ArrayList<MTEHatchCustomFluidBase>}，{@code :75}）。
 * 那条表只收 {@code MTEHatchCustomFluidBase}（{@code :207-209}），而本模组的蓄水仓端口是
 * {@code MTEHatchReservoir → MTEHatchFluidGenerator → MTEHatchInput}——<b>不是 CustomFluidBase</b>，所以它进不了
 * 蒸汽族那张专用表，只能走 GT 自己的 {@code mInputHatches}。</p>
 *
 * <p><b>为什么这条注入仍然需要，而不是多余。</b>两种情形里它是救命的、另一种里它是彻底的 no-op：</p>
 * <ul>
 * <li><b>端口已在 {@code mInputHatches}</b>（{@code HatchRoles.pe$registerPort} 的 {@code case PRIVATE_WATER} 写的就是
 * 这张表，{@code MTEMultiBlockBase.addInputHatchToMachineList} 的 {@code instanceof MTEHatchInput} 对它是真的）：基类
 * 已经把它加进返回值，本注入按<b>对象同一性</b>去重后会一个字节都不加 —— 不会出现同一罐水被数两次、
 * 也不会让 {@code depleteInput} 抽错那一份。</li>
 * <li><b>端口因为任何原因没进那张表</b>（结构检查时方块还没被收集、端口晚建、宿主列表被 GT++ 的覆写重置过）：
 * 基类看不见它，本注入把罐里的水补进返回值，机器就能匹配配方了。</li>
 * </ul>
 *
 * <p><b>去重判据是对象同一性（{@code ==}），不是 {@code equals}。</b>基类加进返回值的就是
 * {@code tHatch.getFillableStack()} 返回的那个 {@code FluidStack}（{@code MTEBasicTank.java:108-112} 直接答
 * {@code mFluid}），也就是本注入要补的<b>同一个对象</b>。用 {@code ==} 判，两种情形才真的分得开：已经收进去的
 * 恒等命中、跳过；没收进去的必然不同一、补上。用 {@code equals} 会把「另一种来源的等价流体」也当成重复而漏补。</p>
 *
 * <p><b>只认本模组的蓄水仓端口。</b>遍历 {@code mInputHatches} 时只挑
 * {@code instanceof MTEHatchReservoirPort} 的，别的舱一眼都不多看；没有这种端口的机器付一次空循环。</p>
 *
 * <p><b>出错不接管。</b>整个注入体包在 {@code try/catch(Throwable)} 里，异常时返回值原封不动 —— 一台机器绝不会
 * 因为这条诊断而匹配不到配方。</p>
 */
@Mixin(value = SteamMultiMachineBase.class, remap = false)
public abstract class PeGtSteamWaterIntakeMixin {

    /** {@code SteamMultiMachineBase.java:1335} —— 带颜色过滤的那份，配方检索走这条。 */
    @Inject(
        method = "getStoredFluidsForColor(Ljava/util/Optional;)Ljava/util/ArrayList;",
        at = @At("RETURN"),
        cancellable = true,
        require = 1)
    private void pe$appendReservoirForColor(Optional<Byte> color,
        CallbackInfoReturnable<ArrayList<FluidStack>> cir) {
        try {
            final ArrayList<FluidStack> list = cir.getReturnValue();
            if (list == null) return;
            if (pe$appendReservoir(list)) cir.setReturnValue(list);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtSteamWaterIntakeMixin.pe$appendReservoirForColor", t);
        }
    }

    /** {@code SteamMultiMachineBase.java:880} —— 不带颜色的那份，扣料与配方锁定走这条。 */
    @Inject(method = "getStoredFluids()Ljava/util/ArrayList;", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$appendReservoir(CallbackInfoReturnable<ArrayList<FluidStack>> cir) {
        try {
            final ArrayList<FluidStack> list = cir.getReturnValue();
            if (list == null) return;
            if (pe$appendReservoir(list)) cir.setReturnValue(list);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtSteamWaterIntakeMixin.pe$appendReservoir", t);
        }
    }

    /**
     * {@code SteamMultiMachineBase.java:580} —— <b>消耗那一条腿</b>。基类只从三张蒸汽专用表里 drain：
     * {@code mSteamInputFluids} → {@code mSteamBigInputFluids} → {@code mSteamWirelessInputFluids}（{@code :582/:594/:606}），
     * <b>三张里都没有 {@code mInputHatches}</b>。本模组的蓄水仓与人工输入仓端口恰好只在那张表里，所以永远扣不到它们的水。
     *
     * <p>先自己试着扣：扣到了就答 {@code true}；扣不到就<b>什么都不做</b>，把调用原样交给基类（它那三张表里可能有真正的
     * 蒸汽专用舱）。模拟—确认两步与基类逐字同构（{@code drain(amount,false)} 再 {@code drain(amount,true)}），所以不会
     * 出现「扣了一半又落回基类」的双扣。</p>
     */
    @Inject(method = "depleteInput(Lnet/minecraftforge/fluids/FluidStack;)Z", at = @At("HEAD"), cancellable = true,
        require = 1)
    private void pe$drainReservoir(FluidStack aLiquid, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (aLiquid == null || aLiquid.amount <= 0) return;
            if (pe$drainOurPorts(aLiquid)) cir.setReturnValue(Boolean.TRUE);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtSteamWaterIntakeMixin.pe$drainReservoir", t);
        }
    }

    /** 只在本模组那两个流体端口里找同种流体；扣满才真扣，否则一个字节不动。 */
    @Unique
    private boolean pe$drainOurPorts(FluidStack want) {
        final List<MTEHatchInput> hatches = ((MTEMultiBlockBase) (Object) this).mInputHatches;
        if (hatches == null) return false;
        for (int i = 0, size = hatches.size(); i < size; i++) {
            final MTEHatchInput hatch = hatches.get(i);
            if (!(hatch instanceof MTEHatchReservoirPort) && !(hatch instanceof MTEHatchManualFluidInputPort)) continue;
            final FluidStack have = hatch.getFluid();
            if (have == null || !have.isFluidEqual(want)) continue;
            final FluidStack test = hatch.drain(want.amount, false);
            if (test == null || test.amount < want.amount) continue;
            final FluidStack done = hatch.drain(want.amount, true);
            if (done != null && done.amount >= want.amount) return true;
        }
        return false;
    }

    /**
     * 把本模组蓄水仓端口里的水按<b>对象同一性</b>去重后补进 {@code list}。
     *
     * @return 是否真的加了东西（没加就不 setReturnValue，返回值原封不动）
     */
    @Unique
    private boolean pe$appendReservoir(List<FluidStack> list) {
        boolean added = false;
        final List<MTEHatchInput> hatches = ((MTEMultiBlockBase) (Object) this).mInputHatches;
        if (hatches == null) return false;
        for (int i = 0, size = hatches.size(); i < size; i++) {
            final MTEHatchInput hatch = hatches.get(i);
            if (!(hatch instanceof MTEHatchReservoirPort)) continue;
            final FluidStack water = hatch.getFillableStack();
            if (water == null || water.amount <= 0) continue;
            if (pe$containsIdentical(list, water)) continue;
            list.add(water);
            added = true;
        }
        return added;
    }

    @Unique
    private static boolean pe$containsIdentical(List<FluidStack> list, FluidStack stack) {
        for (int i = 0, size = list.size(); i < size; i++) {
            if (list.get(i) == stack) return true;
        }
        return false;
    }
}
