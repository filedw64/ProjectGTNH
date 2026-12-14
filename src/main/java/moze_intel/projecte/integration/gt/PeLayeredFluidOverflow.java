package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import moze_intel.projecte.utils.PELogger;

/**
 * 蒸馏塔族"下标 ≥ 层数"的那些流体：<b>宿主按层投递之后，剩下的交给本模组角色 5 的仓室</b>。
 *
 * <p><b>为什么需要这一块。</b>四个蒸馏塔宿主的 {@code addFluidOutputs} 都是"第 i 个流体交给第 i 层"的下标循环
 * （{@code MTEDistillationTower.java:269-278}、bartworks {@code MTEMegaDistillTower.java:427-433}、GT++
 * {@code MTESpargeTower.java:292-302} 与 {@code MTEAdvDistillationTower.java:331-346}），循环界是
 * {@code i < outputFluids.length && i < mOutputHatchesByLayer.size()}。石化模块的配方带 14/15 个流体产物，塔只有
 * 11/12 层，于是下标 ≥ 层数的流体<b>连 dumpFluid 都没被调用过</b>——只豁免空间检查（{@link PeOutputSpaceBypass}）
 * 只能让机器不卡停，救不回那几个流体。这里补的就是那一刀。</p>
 *
 * <p><b>为什么注入在 {@code addFluidOutputs} 的 RETURN。</b>宿主自己的循环先跑完，它已经投过 0..层数-1 的每一个
 * 下标；返回值处只知道"哪些下标没有层"（{@link #extras}），于是重复投递在这一层上就不可能发生——不需要标记、不需要
 * 比较"这一层收没收下"，也不需要知道宿主的 {@code dumpFluid} 返回了什么。<b>AdvDT 的 Distillery 模式</b>是唯一的例外：
 * 那一支对每个流体调 {@code addOutput}（{@code :342-344}，它自己会走遍所有层），所以它本来就全投了；注入体用
 * {@code getRecipeMap() != RecipeMaps.distillationTowerRecipes} 把那一支整段跳过（{@code Mode.Distillery} 的配方表是
 * {@code RecipeMaps.distilleryRecipes}，{@code :412-431}）。</p>
 *
 * <p><b>为什么在宿主的层列表里找端口。</b>蒸馏塔族不保证把输出仓写进继承的平铺 {@code mOutputHatches}
 * （{@code PeLayeredOutputHatchAdder} 的类注释就是讲这件事），所以 {@link #deliver} 只在层列表里找
 * {@code MTEHatchOutputMEPort}，找不到就什么都不做。</p>
 *
 * <p><b>没有角色 5 的机器逐字不变。</b>{@link #extras} 在层数够时返回空数组，那一句是一次整数比较、不碰任何列表；
 * 层数不够时也只在这台机器上扫一遍自己的层列表，扫不到端口（角色关掉、或者仓室不在层列表里）就原样返回——流体仍然
 * 按宿主今天的行为被丢弃，一个字节都没改。整个类不缓存任何东西，也不写任何字段。</p>
 */
public final class PeLayeredFluidOverflow {

    /** 层数够时的空答案：不分配。 */
    private static final int[] PE_NONE = new int[0];

    private PeLayeredFluidOverflow() {}

    /**
     * <b>"哪些下标没有层"的唯一实现点。</b>返回 {@code [layerCount, fluidCount)} 的全部下标；层数 ≥ 流体数时返回空数组。
     *
     * <p>四个注入体都只调这一个函数，所以"超出"的定义不会在四份代码里漂移。层数为 0（结构尚未成形、或层列表还没被
     * {@code checkMachine} 建起来）时全部下标都算超出——但那时层列表里也不可能有端口，{@link #deliver} 会在找端口那一步
     * 原样返回，所以这个答案不会造成任何投递。</p>
     */
    public static int[] extras(int fluidCount, int layerCount) {
        if (fluidCount <= 0) return PE_NONE;
        final int layers = Math.max(0, Math.min(layerCount, fluidCount));
        if (layers >= fluidCount) return PE_NONE;
        final int[] out = new int[fluidCount - layers];
        for (int i = 0; i < out.length; i++) out[i] = layers + i;
        return out;
    }

    /**
     * 把超出层数的流体交给层列表里<b>开着角色 5</b> 的本模组端口；没有这样的端口就什么都不做。
     *
     * <p>收下的判定与 GT 自己的 {@code dumpFluid}（{@code MTEMultiBlockBase.java:1540-1552}）逐句同形：先问
     * {@code canFillFluid()}（角色关掉时它是 false，这也是"角色没开就与今天一样"的那道门），再用
     * {@code fill(copy, false)} 试收，能收下整份才真写 {@code fill(copy, true)}。端口自己的缓存没有总量上限
     * （{@code MTEHatchOutputMEPort.canAcceptFluid}），所以"收不下"只可能是流体锁把它挡在外面。</p>
     */
    public static void deliver(FluidStack[] outputs,
        List<? extends List<? extends MTEHatchOutput>> layers) {
        if (outputs == null || layers == null) return;
        final int[] extra = extras(outputs.length, layers.size());
        if (extra.length == 0) return;
        final List<MTEHatchOutputMEPort> ports = pe$ports(layers);
        if (ports.isEmpty()) return;
        int delivered = 0;
        for (int i = 0; i < extra.length; i++) {
            final FluidStack fluid = outputs[extra[i]];
            if (fluid == null || fluid.amount <= 0) continue;
            for (int p = 0, size = ports.size(); p < size; p++) {
                final MTEHatchOutputMEPort port = ports.get(p);
                final FluidStack copy = fluid.copy();
                if (port.fill(copy, false) < copy.amount) continue;
                port.fill(copy, true);
                delivered++;
                break;
            }
        }
        if (delivered > 0 && GTHatchConfig.outputDebug()) {
            if (GTHatchConfig.debug()) PELogger.logInfo("[PEOut] layered overflow: rows=" + delivered + " excess=" + extra.length + " layers="
                + layers.size());
        }
    }

    /** 层列表里所有能收东西的本模组端口；只在确实有超出下标的那一支上调用一次。 */
    private static List<MTEHatchOutputMEPort> pe$ports(List<? extends List<? extends MTEHatchOutput>> layers) {
        final List<MTEHatchOutputMEPort> ports = new ArrayList<>(2);
        for (int i = 0, size = layers.size(); i < size; i++) {
            final List<? extends MTEHatchOutput> layer = layers.get(i);
            if (layer == null) continue;
            for (int j = 0, count = layer.size(); j < count; j++) {
                final MTEHatchOutput hatch = layer.get(j);
                if (hatch instanceof MTEHatchOutputMEPort && ((MTEHatchOutputMEPort) hatch).canFillFluid()) {
                    ports.add((MTEHatchOutputMEPort) hatch);
                }
            }
        }
        return ports;
    }
}
