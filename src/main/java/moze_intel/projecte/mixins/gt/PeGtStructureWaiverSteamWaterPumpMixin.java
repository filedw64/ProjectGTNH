package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gtPlusPlus.xmod.gregtech.common.tileentities.machines.multi.processing.steam.MTESteamWaterPump;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * 蒸汽抽水机（{@code MTESteamWaterPump}）的两条 {@code EXACT} 仓室数量要求：本模组超级仓室挂在这座结构上时不再生效。
 *
 * <p><b>站点（行号已复核，与 {@code Temp/waiver/sites.md} S2 第 3 行一致）。</b>
 * {@code MTESteamWaterPump.java:207}：
 * {@code if (this.mOutputHatches.size() != 1 || this.mSteamInputFluids.size() != 1) return false;} —— <b>两半都豁免</b>。
 * 中间那条 {@code if (!checkPiece(...)) return false;}（{@code :203-205}）和末尾的
 * {@code return mCountCasing >= 9;}（{@code :210}）照旧。</p>
 *
 * <p><b>为什么两半都豁免、而这不违反"能源仓族整族不豁免"。</b>{@code mSteamInputFluids} 是蒸汽<b>流体</b>仓
 * （{@code MTESteamMultiBase.java:75}，{@code ArrayList<MTEHatchCustomFluidBase>}），不是 {@code mEnergyHatches} /
 * {@code mExoticEnergyHatches} / {@code mDynamoHatches} / {@code mTecTech*} 任何一族；"恰好 1 个能源仓"那道硬闸管的是
 * 电力仓，不是这台蒸汽机。用户明令封锁的六个字段名在本文件里<b>一个字都没出现</b>。另外这条要求是
 * {@code A != 1 || B != 1} 的合取式失败判定：只豁免其中一半，另一半照样能把结构挡回去，等于什么都没做——所以要豁免就
 * 必须两半都豁免，这是"该要求不生效"的唯一完整形态。</p>
 *
 * <p><b>为什么 {@code ordinal = 0} 与 {@code ordinal = 1}。</b>{@code javap -p -c} 实测
 * {@code checkMachine} 里 {@code Ljava/util/ArrayList;size()I} 一共出现<b>两次</b>，顺序为：偏移 {@code :28} 紧跟
 * {@code getfield mOutputHatches:Ljava/util/ArrayList;}（{@code :25}）→ <b>ordinal 0</b>；偏移 {@code :39} 紧跟
 * {@code getfield mSteamInputFluids:Ljava/util/ArrayList;}（{@code :36}）→ <b>ordinal 1</b>。两个字段的静态类型都是
 * {@code ArrayList}，落在同一个 {@code target} 上，只能靠 {@code ordinal} 分辨——不写 {@code ordinal} 会让一个注入同时命中
 * 两处，写反了会把"蒸汽必须 1 个"和"输出必须 1 个"对调。方法里没有第三处 {@code ArrayList.size()}。</p>
 *
 * <p><b>豁免值为什么是 1。</b>两半原文都是"必须恰好 1 个"，所以门卫为真时都返回 {@code 1}：{@code 1 != 1} 为假。
 * 改的是对宿主自己那两个列表的<b>计数答案</b>，没有构造任何列表、没有往任何一个列表里塞对象。</p>
 *
 * <p><b>门卫第一行，未豁免时原答案一个字节都不变。</b>两个注入体都是"门卫取反提前返回 + 原样调用宿主的 {@code size()}
 * 兜底"；门卫为真时那次 {@code size()} 连求值都不发生。这是 {@code PeGtOutputSpaceBypassMixin.java:43-52} 的
 * {@code A || stock()} 短路在"返回值是 int"时的等价写法。两侧分开两个 redirect，不做联合开关，这样一侧豁免不会带动另一侧。</p>
 *
 * <p><b>Package note。</b>文件在 {@code mixins/gt}，但第一行声明 {@code moze_intel.projecte.mixins.ae2}——GTNHGradle 只
 * 加载 {@code mixins.ProjectE.json} 一个配置文件，其 {@code package} 是 {@code moze_intel.projecte.mixins.ae2}（同
 * {@code PeGtInitMixin} 的类注释）。本类需由 {@code AEMixinPlugin.getMixins()} 按名登记。</p>
 */
@Mixin(value = MTESteamWaterPump.class, remap = false)
public abstract class PeGtStructureWaiverSteamWaterPumpMixin {

    /** {@code MTESteamWaterPump.java:207} 前半：输出仓必须恰好 1 个。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveOutputHatchCount(ArrayList<?> hatches) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return hatches.size();
        return 1;
    }

    /** {@code MTESteamWaterPump.java:207} 后半：蒸汽输入<b>流体</b>仓必须恰好 1 个（蒸汽不是能源仓）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 1), require = 1)
    private int pe$waiveSteamInputCount(ArrayList<?> fluids) {
        if (!PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this)) return fluids.size();
        return 1;
    }
}
