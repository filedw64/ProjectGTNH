package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * <b>角色 7 的输入回收（v4-b）在未锁定配方上的接入点</b>：在 {@code GTRecipe#consumeInput} 的两端夹一次 HEAD 快照 /
 * RETURN 差量，把"本批每种物品实际被消耗了多少"交给宿主方块
 * （{@link MTEHatchProjectEBase#pe$onInputsConsumed(ItemStack[])}）。
 *
 * <p><b>为什么还要第二个注入点。</b>切片一只接了 {@code SingleRecipeCheck#checkRecipeInputs(true, …)}
 * （{@code PeGtRecipeInputMixin}），而 {@code ParallelHelper#determineParallel} 只有在<b>配方锁定且检查器已建好</b>时
 * 才走那一条；未锁定的机器走 {@code inputConsumer.consume}，默认实现就是本方法（{@code ParallelHelper.java:118}
 * 的 {@code inputConsumer = GTRecipe::consumeInput}，调用点 :485/:490/:492/:517）。不给这一条挂回收，绝大多数机器
 * （没有开配方锁定）永远看不到消声仓的返还。</p>
 *
 * <p><b>签名以本机 GT 5.09.51.482 源码为准。</b>{@code GTRecipe.java:487}：
 * {@code public void consumeInput(int amountMultiplier, FluidStack[] aFluidInputs, ItemStack... aInputs)}，字节码
 * 描述符是 {@code (I[Lnet/minecraftforge/fluids/FluidStack;[Lnet/minecraft/item/ItemStack;)V}。{@code require = 1} 会在
 * GT 升版改形时于装载期直接报出来，而不是静默失效。</p>
 *
 * <p><b>它与锁定路径互斥（同一批绝不记两次）。</b>读源码：{@code checkRecipeInputs(true, …)} 只在
 * {@code recipeCheck != null} 分支（{@code ParallelHelper.java:479}、:513），{@code inputConsumer.consume} 只在
 * {@code recipeCheck == null} 的 else 分支（:485/:490/:492、:517），两者在<b>同一次</b> {@code determineParallel} 里不会
 * 同时发生。即使如此，两边仍都经过 {@link MTEHatchProjectEBase#pe$claimRecipeRefundPath(byte)}：本批第一条带真消耗的
 * 路径认领它，另一条路径的注入点零效果退出。批处理模式的第二次真扣、以及锁定检查器构建期的两段真扣，都是<b>同一条
 * 路径</b>的多次调用，各自按自己的差量记账——不存在同一批被算两次的加法。</p>
 *
 * <p><b>宿主怎么找。</b>与锁定路径完全相同：线程内的 {@link MTEHatchProjectEBase#pe$recipeMachine()}（由
 * {@code PeGtParallelHelperMixin} 在 {@code determineParallel} 的两端维护）→
 * {@link PeBigParallel#moduleHost(IVoidable, HatchRole)}，角色传 {@link HatchRole#MUFFLER}（ordinal 6，文档里的"角色
 * 7"）。拿不到机器、或机器上没有开着的消声仓，都答 {@code null}，注入点零效果退出。</p>
 *
 * <p><b>已知覆盖边界。</b>①自定义 {@code InputConsumer}（{@code PeBioVatHost} 的只扣流体、{@code PePcbHost} 的账本、
 * 无线预付的记账）根本不进本方法，所以那些机器不在这一条上回收——这是它们自己的口径，不是漏接。②无线预付的"报价"
 * 会拿输入副本跑一次完整 {@code build()}（{@code PeGtPrepaidHelperMixin#pe$buildPrepaid}），那一次扣的是副本；该 mixin
 * 用 {@link MTEHatchProjectEBase#pe$enterRecipePreview()} 把这段窗口标出来，本注入点的
 * {@code pe$claimRecipeRefundPath} 在预演期间答 {@code false}，不掷骰、不返还真货。③真正提交发生在
 * {@code determineParallel} 之外、桥已清空，所以预付机器的真消耗<b>不在</b>这一条上回收（要接需要机器引用，超出本切片）。</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach - the same note as {@code PeGtRecipeInputMixin}, whose shape this class
 * follows. It is registered in {@code AEMixinPlugin.getMixins()} right after that one.</p>
 */
@Mixin(value = GTRecipe.class, remap = false)
public abstract class PeGtRecipeConsumeMixin {

    /**
     * 本次 {@code consumeInput} 开始时输入数组的那一份拷贝（每种物品一枚 <b>copy</b>，{@code null} = 这一次不该记账）。
     *
     * <p><b>为什么是线程内引用而不是实例字段。</b>{@code GTRecipe} 是<b>全局共享</b>的配方对象（配方表里同一枚对象被所有
     * 机器读），不像 {@code SingleRecipeCheck} 那样一机一份；一次结算没跑完时另一台机器完全可能正在用同一条配方。实例
     * 字段会让两批互相覆盖快照，ThreadLocal 不会。这也与桥的线程模型一致（{@code ParallelHelper} 的结算在同一条服务端
     * 线程上）。</p>
     */
    @Unique
    private static final ThreadLocal<ItemStack[]> pe$ITEM_SNAPSHOT = new ThreadLocal<ItemStack[]>();

    /**
     * 快照点：<b>扣减之前</b>把输入数组抄一份；不在一次结算里（桥为空）、没有物品输入、或 {@code amountMultiplier <= 0}
     * 时什么也不留。
     *
     * <p>参数名与顺序照 GT 源码（{@code GTRecipe.java:487}）；{@code aFluidInputs} 本波不使用——回收只看<b>物品</b>输入，
     * 流体不返还。</p>
     */
    @Inject(
        method = "consumeInput(I[Lnet/minecraftforge/fluids/FluidStack;[Lnet/minecraft/item/ItemStack;)V",
        at = @At("HEAD"),
        require = 1)
    private void pe$snapshotInputs(int amountMultiplier, FluidStack[] aFluidInputs, ItemStack[] aInputs,
        CallbackInfo ci) {
        pe$ITEM_SNAPSHOT.remove();
        if (amountMultiplier <= 0 || aInputs == null || aInputs.length == 0) return;
        // 不在一次结算里：预付提交、碰撞靶室这类直接调用拿不到机器，抄一份也没有宿主可找——直接退出，连拷贝都不做。
        if (MTEHatchProjectEBase.pe$recipeMachine() == null) return;
        try {
            final ItemStack[] snapshot = new ItemStack[aInputs.length];
            boolean any = false;
            for (int i = 0; i < aInputs.length; i++) {
                final ItemStack stack = aInputs[i];
                if (stack == null || stack.stackSize <= 0) continue;
                snapshot[i] = stack.copy();
                any = true;
            }
            if (!any) return;
            pe$ITEM_SNAPSHOT.set(snapshot);
            PEDiagnostics.mark("muffler.unlocked.snapshot");
        } catch (Throwable t) {
            // 快照失败 = 这一批没有回收，与"这个模组不存在"等价；绝不能把异常抛回 GT 的结算。
            pe$ITEM_SNAPSHOT.remove();
            PEDiagnostics.note("PeGtRecipeConsumeMixin.pe$snapshotInputs", t);
        }
    }

    /**
     * 差量点：扣减<b>之后</b>与快照比一次，把本批的真实消耗交给宿主。
     *
     * <p>放在 RETURN 而不是方法体中间：{@code consumeInput} 在 {@code amountMultiplier <= 0} 与"没有物品输入"两处早退，
     * 只有 RETURN 覆盖全部出口——那些出口差量为空、什么也不该发。</p>
     *
     * <p><b>整段包在 try/catch 里。</b>这是注入进结算的代码：一次逃出去的异常会让一台与本模组无关的机器配方结算失败。
     * 失败只留一条 {@link PEDiagnostics#note}，效果等于"这一批没有回收"。</p>
     */
    @Inject(
        method = "consumeInput(I[Lnet/minecraftforge/fluids/FluidStack;[Lnet/minecraft/item/ItemStack;)V",
        at = @At("RETURN"),
        require = 1)
    private void pe$consumeDelta(int amountMultiplier, FluidStack[] aFluidInputs, ItemStack[] aInputs, CallbackInfo ci) {
        final ItemStack[] snapshot = pe$ITEM_SNAPSHOT.get();
        pe$ITEM_SNAPSHOT.remove();
        if (snapshot == null || aInputs == null) return;
        try {
            final ItemStack[] consumed = pe$consumedTypes(snapshot, aInputs);
            if (consumed == null || consumed.length == 0) return;
            PEDiagnostics.mark("muffler.unlocked.delta");
            final MTEHatchProjectEBase host = pe$host();
            // 宿主不在 / 角色关掉：一次随机数都不消耗（PLAN §0.0 HOLD 1 的实现接入点第 3 条）。
            if (host == null) return;
            // 同一批只让一条路回收（见 MTEHatchProjectEBase#pe$claimRecipeRefundPath）：若锁定路径已经认领了这一批，
            // 这里零效果退出；本路径自己的第二次真扣（批处理模式）走同一个 path 值，照常记账。
            if (!MTEHatchProjectEBase.pe$claimRecipeRefundPath(MTEHatchProjectEBase.PE_RECIPE_PATH_UNLOCKED)) return;
            host.pe$onInputsConsumed(consumed);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtRecipeConsumeMixin.pe$consumeDelta", t);
        }
    }

    /**
     * <b>快照减现状：每种物品总共被扣了几枚。</b>
     *
     * <p>与 {@code PeGtRecipeInputMixin#pe$consumedTypes} 同一份算法（那边是锁定的 {@code checkRecipeInputs}，这里是
     * 未锁定的 {@code consumeInput}）：逐位置做差（{@code consumeInput} 只把 {@code stackSize} 减下去，数组元素的身份与
     * 顺序都不动），再按 {@link GTUtility#areStacksEqual(ItemStack, ItemStack)} 归并——同一个物品可能横跨几格，
     * 而"逐类型 floor"要求合计之后再取整（分格取整会多送余数）。</p>
     *
     * <p>合计超过 {@code Integer.MAX_VALUE} 枚时按 {@code int} 顶格（{@code ItemStack.stackSize} 的类型边界，也是
     * {@code pe$onInputsConsumed} 的入参形状）：只有"单类输入超过 21 亿枚"才会碰到，正常机器的每格上限远低于它。</p>
     *
     * @return 每类一枚 {@code copy}、{@code stackSize} = 本批消耗量；没有任何消耗时答 {@code null}
     */
    private static ItemStack[] pe$consumedTypes(ItemStack[] before, ItemStack[] after) {
        final List<ItemStack> types = new ArrayList<>();
        final List<Long> amounts = new ArrayList<>();
        final int length = Math.min(before.length, after.length);
        for (int i = 0; i < length; i++) {
            final ItemStack was = before[i];
            if (was == null) continue;
            final int left = after[i] == null ? 0 : after[i].stackSize;
            final int used = was.stackSize - left;
            if (used <= 0) continue;
            int match = -1;
            for (int t = 0; t < types.size(); t++) {
                if (GTUtility.areStacksEqual(types.get(t), was)) {
                    match = t;
                    break;
                }
            }
            if (match < 0) {
                types.add(was.copy());
                amounts.add((long) used);
            } else {
                amounts.set(match, amounts.get(match) + (long) used);
            }
        }
        if (types.isEmpty()) return null;
        final ItemStack[] out = new ItemStack[types.size()];
        for (int t = 0; t < out.length; t++) {
            final ItemStack type = types.get(t);
            type.stackSize = (int) Math.min(amounts.get(t).longValue(), (long) Integer.MAX_VALUE);
            out[t] = type;
        }
        return out;
    }

    /**
     * 宿主方块：<b>这一批属于哪台机器</b>，以及那台机器里开着角色 7 的本模组方块。
     *
     * <p>链路与 {@code PeGtRecipeInputMixin#pe$host} 完全相同：线程内的当前机器
     * （{@link MTEHatchProjectEBase#pe$recipeMachine()}）→ {@link PeBigParallel#moduleHost(IVoidable, HatchRole)}，角色传
     * {@link HatchRole#MUFFLER}（ordinal 6）。拿不到就答 {@code null}——注入点因此零效果退出，而不是猜一个方块。</p>
     */
    private static MTEHatchProjectEBase pe$host() {
        try {
            final IVoidable machine = MTEHatchProjectEBase.pe$recipeMachine();
            if (machine == null) return null;
            return PeBigParallel.moduleHost(machine, HatchRole.MUFFLER);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtRecipeConsumeMixin.pe$host", t);
            return null;
        }
    }
}
