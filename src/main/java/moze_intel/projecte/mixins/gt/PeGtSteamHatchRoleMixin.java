package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.base.MTESteamMultiBase;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * <b>蒸汽多方块（GT++ {@code MTESteamMultiBase} 族）的舱位收集器：让我们方块占得住输出总线那个位置。</b>
 *
 * <p><b>为什么需要第二个收集器钩子。</b>{@link PeGtHatchRoleMixin} 挂在 GT 的
 * {@code MTEMultiBlockBase.addToMachineList}（{@code :1938}）上，那是绝大多数多方块机器逐格收集舱位的方法。可
 * {@code MTESteamMultiBase.addToMachineList}（{@code MTESteamMultiBase.java:192-224}）是一次<b>完整覆写、全程没有
 * {@code super.addToMachineList(...)}</b>，它只认四种舱：</p>
 *
 * <pre>
 * MTEHatchCustomFluidBase            -> mSteamInputFluids
 * MTEHatchSteamBusInput              -> mSteamInputs
 * MTEHatchSteamBusOutput / MTEHatchVoidBus -> mSteamOutputs
 * MTEHatchInput                      -> mInputHatches
 * 其余一律 aDidAdd = false</pre>
 *
 * <p>本模组的方块一样都不匹配，于是这个收集器对它答 {@code false}，结构检查把那个位置当成空舱位：方块既没进
 * {@code mOutputBusses}，也没进 {@code mSteamOutputs}。实机证据（探针 2026-11-23，大型蒸汽破碎机）：</p>
 *
 * <pre>
 * B|machine=LargeSteamCrusher|size=0|nulls=0            ← getItemOutputSlots 返回空表
 * A|machine=LargeSteamCrusher|setMaxParallelArg=32768|maxParallel=0|isItemFull=true|roleCount=0
 *                              ^ roleCount=0 = mOutputBusses 里一个本模组方块都没有</pre>
 *
 * <p>{@code getItemOutputSlots} 随后算出 {@code tSlotsFree == 0} → {@code batch == 0} →
 * {@code isItemFull = true} → 机器报「物品输出空间不足」，一配都不跑。<b>这不是输出空间不够，是这个方块根本没被
 * 收下。</b></p>
 *
 * <p><b>SNL 的 {@code SteamMultiMachineBase} 不必单独处理。</b>它的 {@code addToMachineList}
 * （{@code SteamMultiMachineBase.java:494}）第一句就是 {@code super.addToMachineList(...)}，而那个 {@code super}
 * 正是本 mixin 的目标方法；这里答 {@code true} 之后 SNL 的 {@code aDidAdd} 已经是真值，它自己那两个分支
 * （{@code WirelessSteamEnergyHatch} / {@code CustomFluidHatch}）不影响结论。</p>
 *
 * <p><b>零影响。</b>{@link HatchRoles#pe$isProjectEHatch} 是第一个判断：不是本模组方块的格子原样交给 GT++ 自己的
 * 分发，一个字段都不动。只有真的是本模组方块时才会走到 {@link HatchRoles#pe$attach}——那一步本身还会再判一次
 * 总开关与「有没有注册到任何角色」，答 {@code false} 时这个位置仍然按空舱位处理，与没有本模组时完全一致。</p>
 *
 * <p><b>为什么是 HEAD + cancellable。</b>要的是「这个位置我收下了」这个答案本身：GT++ 的方法是纯分发，没有任何
 * 需要保留的副作用（它只在认得的舱上做 {@code addToMachineListInternal} 与纹理刷新），而
 * {@link HatchRoles#pe$attach} 已经把方块与它的每个端口写进了宿主真正会读的那些列表、并刷了纹理。让原方法继续跑只会
 * 再问一遍 instanceof 然后答 false。</p>
 */
@Mixin(value = MTESteamMultiBase.class, remap = false)
public abstract class PeGtSteamHatchRoleMixin {

    /** {@code MTESteamMultiBase.java:192}: 蒸汽族逐格收集舱位的方法，覆写了 GT 的那个且不调 {@code super}。 */
    @Inject(
        method = "addToMachineList(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z",
        at = @At("HEAD"),
        cancellable = true,
        require = 1)
    private void pe$collectSteam(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.steam");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            // "Nothing registered" answers exactly like a block GT++ does not know: the slot counts as empty.
            cir.setReturnValue(HatchRoles.pe$attach((MTEMultiBlockBase) (Object) this, aTileEntity, aBaseCasingIndex));
        } catch (Throwable t) {
            // No setReturnValue: the only safe answer is the stock one, and the guard above may itself be what failed.
            PEDiagnostics.note("collect.steam", t);
        }
    }
}
