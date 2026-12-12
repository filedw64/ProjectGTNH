package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;
import moze_intel.projecte.integration.gt.PeMufflerRefund;
import moze_intel.projecte.integration.gt.PEDiagnostics;

/**
 * <b>角色 7 的输入回收（v4-b）的唯一接入点</b>：在 {@code SingleRecipeCheck#checkRecipeInputs} 的两端夹一次
 * HEAD 快照 / RETURN 差量，把"本批每种物品实际被消耗了多少"交给宿主方块
 * （{@link MTEHatchProjectEBase#pe$onInputsConsumed(ItemStack[])}）。
 *
 * <p><b>为什么挂在这里（PLAN §0.0 HOLD 1 的"实现接入点"第 1 条）。</b>配方结算扣物品的权威点是这个方法：
 * {@code consumeInputs == true} 时它<b>就地扣减传入的数组</b>（{@code SingleRecipeCheck.java:163-186}：按
 * {@code ItemId} 归并、逐叠 {@code stackSize -= paid}，余额写回 {@code runningCost}），所以在 HEAD 抄一份、
 * 在 RETURN 做差就能得到真凭实据的消耗量——不依赖任何机器字段，也不依赖"这一批的并行数"这类转手就可能变形的数。
 * 一次 {@code checkRecipeInputs(true, …)} 调用 = 一批，<b>掷骰与差量都挂在同一次调用上</b>，天然"每批一次"，
 * 不需要幂等计数、不需要账本。</p>
 *
 * <p><b>为什么不是 {@code MTEMultiBlockBase#depleteInput}。</b>主流 {@code ProcessingLogic} 机器不经过它
 * （PLAN 明写），只有锅炉/柴油机/采矿场等自写消耗的机器用；挂在那里会把绝大多数宿主漏掉。</p>
 *
 * <p><b>签名以本机 GT 5.09.51.482 源码为准，而不是 PLAN 里那份转述。</b>PLAN 写的是
 * {@code checkRecipeInputs(boolean, int, ItemStack[], FluidStack[], GTRecipe)} 六参数；源码（
 * {@code D:\\Minecraft\\GT5-Unofficial-5.09.51.482-sources\\gregtech\\api\\recipe\\check\\SingleRecipeCheck.java:129}）
 * 只有<b>四参数</b>：{@code public int checkRecipeInputs(boolean consumeInputs, int maxParallel, ItemStack[] itemInputs,
 * FluidStack[] fluidInputs)}。全树 grep 也只有这一个声明与三个调用点（{@code ProcessingLogic.java:404} 用
 * {@code false} 做试探、{@code ParallelHelper.java:479} 与 :513 用 {@code true} 真扣）。注入按源码的四参数形写；
 * 若以后 GT 升版改成别的形状，{@code require = 1} 会在装载时直接报出来，而不是静默失效。</p>
 *
 * <p><b>{@code consumeInputs == false} 时必须原样退出去。</b>{@code ProcessingLogic.java:404} 用
 * {@code checkRecipeInputs(false, 1, …)} 问"这配方还能不能做"，那一次<b>什么也没消耗</b>：快照与差量相等、
 * 差量恒空。真去算一遍不但白做功，还会因为 {@code maxParallel == 1} 与真实批次混在一起而让"每批一次"的语义变糊。
 * 所以 HEAD 里第一件事就是清空快照并 return（RETURN 那一侧因此看到空快照直接退出）——这一条是契约，别省。</p>
 *
 * <p><b>宿主怎么找：复用已有的"机器 → 本模组方块"注册表，不新造第二个。</b>
 * {@code SingleRecipeCheck} <b>不持有机器引用</b>（源码字段只有 {@code recipe} / {@code recipeMap} / {@code itemCost} /
 * {@code fluidCost}，:59-67），机器在<b>调用方</b> {@code ParallelHelper.machine}（{@code ParallelHelper.java:29}，
 * 类型 {@code IVoidable}）。桥是 {@link MTEHatchProjectEBase#pe$recipeMachine()}：那个线程内引用由
 * {@code PeGtParallelHelperMixin} 在 {@code ParallelHelper#determineParallel()} 的 HEAD/RETURN 上立起与清掉（两次真扣料
 * 都在那个方法体里）。本类随后调 {@link PeBigParallel#moduleHost(IVoidable, HatchRole)}（内部走 {@code remember}/
 * {@code hostOf} 那张 {@code WeakHashMap}），传 {@link HatchRole#MUFFLER}（<b>ordinal 6</b>，文档里的"角色 7"，R2）——
 * 它同时回答了"方块是否真的挂在机器上（消声仓列表里有它）"与"角色是否开着"，返回 {@code null} 就是"这台机器没有
 * 消声仓"。</p>
 *
 * <p><b>差量算法（第二步的输入）。</b>HEAD 里 {@code stack.copy()} 出快照（<b>必须 copy</b>：同一批的
 * {@code stackSize} 会被就地扣减，存引用等于存了个空）；RETURN 里按位置做差（GT 只改 {@code stackSize}、不换数组元素），
 * 再按 {@link GTUtility#areStacksEqual(ItemStack, ItemStack)} 归并成"每种物品一份合计"——NBT 敏感，正是
 * {@code SingleRecipeCheck} 自己的 {@code ItemId} 语义。差量为空 / 宿主为 {@code null} / 角色关掉 → 直接 return，
 * 一次随机数都不消耗。</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares
 * {@code moze_intel.projecte.mixins.ae2}, the one package the single loaded config can reach - the same note as
 * {@code PeGtAirIntakeMixin}, whose shape this class follows. It is registered in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = SingleRecipeCheck.class, remap = false)
public abstract class PeGtRecipeInputMixin {

    /**
     * 本次 {@code checkRecipeInputs} 开始时输入数组的那一份拷贝（每种物品一枚 <b>copy</b>，{@code null} = 这一次不该
     * 记账：非消耗调用、或 HEAD 还没跑完）。
     *
     * <p>为什么是实例字段：一个 {@code SingleRecipeCheck} 属于一台机器的配方锁定，批与批之间不会重入（同一台机器的
     * 结算在同一条服务端线程上一层层走），所以一个字段就够；这也避免给每次调用分配一个容器。</p>
     */
    private ItemStack[] pe$itemSnapshot;

    /**
     * 快照点：<b>扣减之前</b>把输入数组抄一份，{@code consumeInputs == false} 时什么也不留。
     *
     * <p>参数名与顺序照 GT 源码（{@code SingleRecipeCheck.java:129}）；{@code maxParallel} 与 {@code fluidInputs}
     * 本波不使用——回收只看<b>物品</b>输入（v4-b 的"本次实际被消耗的物品输入"），流体不返还。</p>
     */
    @Inject(
        method = "checkRecipeInputs(ZI[Lnet/minecraft/item/ItemStack;[Lnet/minecraftforge/fluids/FluidStack;)I",
        at = @At("HEAD"),
        require = 1)
    private void pe$snapshotInputs(boolean consumeInputs, int maxParallel, ItemStack[] itemInputs,
        FluidStack[] fluidInputs, CallbackInfoReturnable<Integer> cir) {
        this.pe$itemSnapshot = null;
        // 契约（见类注释）：试探调用不消耗任何东西，因此不记账、不掷骰、也不留快照。
        if (!consumeInputs) return;
        if (itemInputs == null || itemInputs.length == 0) return;
        try {
            final ItemStack[] snapshot = new ItemStack[itemInputs.length];
            boolean any = false;
            for (int i = 0; i < itemInputs.length; i++) {
                final ItemStack stack = itemInputs[i];
                if (stack == null || stack.stackSize <= 0) continue;
                snapshot[i] = stack.copy();
                any = true;
            }
            if (!any) return;
            this.pe$itemSnapshot = snapshot;
            PEDiagnostics.mark("muffler.snapshot");
        } catch (Throwable t) {
            // 快照失败 = 这一批没有回收，与"这个模组不存在"等价；绝不能把异常抛回 GT 的结算。
            this.pe$itemSnapshot = null;
            PEDiagnostics.note("PeGtRecipeInputMixin.pe$snapshotInputs", t);
        }
    }

    /**
     * 差量点：扣减<b>之后</b>与快照比一次，把本批的真实消耗交给宿主。
     *
     * <p>放在 RETURN 而不是方法体中间：{@code checkRecipeInputs} 有多个出口（配方不够时 {@code return 0}，:146/:156），
     * 只有 RETURN 覆盖全部——包括"这一批一枚都没扣"的那条 {@code return 0}，那里差量为空、什么也不该发。</p>
     *
     * <p><b>整段包在 try/catch 里。</b>这是注入进结算的代码：一次逃出去的异常会让一台与本模组无关的机器配方检查失败。
     * 失败只留一条 {@link PEDiagnostics#note}，效果等于"这一批没有回收"。</p>
     */
    @Inject(
        method = "checkRecipeInputs(ZI[Lnet/minecraft/item/ItemStack;[Lnet/minecraftforge/fluids/FluidStack;)I",
        at = @At("RETURN"),
        require = 1)
    private void pe$consumeDelta(boolean consumeInputs, int maxParallel, ItemStack[] itemInputs,
        FluidStack[] fluidInputs, CallbackInfoReturnable<Integer> cir) {
        final ItemStack[] snapshot = this.pe$itemSnapshot;
        this.pe$itemSnapshot = null;
        if (snapshot == null || itemInputs == null || cir.getReturnValue() <= 0) return;
        try {
            final ItemStack[] consumed = pe$consumedTypes(snapshot, itemInputs);
            if (consumed == null || consumed.length == 0) return;
            PEDiagnostics.mark("muffler.delta");
            final MTEHatchProjectEBase host = pe$host();
            // 宿主不在 / 角色关掉：一次随机数都不消耗（PLAN §0.0 HOLD 1 的实现接入点第 3 条）。
            if (host == null) return;
            // 同一批只让一条路回收（MTEHatchProjectEBase#pe$claimRecipeRefundPath）：锁定路先到先得；若未锁定路
            // （GTRecipe#consumeInput）已经认领了这一批，这里零效果退出，绝不把同一批消耗再回收一次。
            if (!MTEHatchProjectEBase.pe$claimRecipeRefundPath(MTEHatchProjectEBase.PE_RECIPE_PATH_LOCKED)) return;
            host.pe$onInputsConsumed(consumed);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtRecipeInputMixin.pe$consumeDelta", t);
        }
    }

    /**
     * <b>快照减现状：每种物品总共被扣了几枚。</b>
     *
     * <p>逐位置做差（{@code SingleRecipeCheck} 只把 {@code stackSize} 减下去，数组元素的身份与顺序都不动），再按
     * {@link GTUtility#areStacksEqual(ItemStack, ItemStack)} 归并——同一个物品可能横跨几格，{@code ItemId} 正是这么
     * 看待它们的，而"逐类型 floor"要求合计之后再取整（分格取整会多送余数）。</p>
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
     * <p>链路只有两跳：线程内的当前机器（{@link MTEHatchProjectEBase#pe$recipeMachine()}，由
     * {@code PeGtParallelHelperMixin} 在 {@code ParallelHelper#determineParallel} 的两端维护）→
     * {@link PeBigParallel#moduleHost(IVoidable, HatchRole)}（<b>唯一</b>那张"机器 → 方块"表），角色传
     * {@link HatchRole#MUFFLER}（ordinal 6）。拿不到机器、或那台机器没有开着角色 7 的方块，都答 {@code null}——
     * 注入点因此零效果退出，而不是猜一个方块。</p>
     */
    private MTEHatchProjectEBase pe$host() {
        try {
            final IVoidable machine = MTEHatchProjectEBase.pe$recipeMachine();
            if (machine == null) return null;
            return PeBigParallel.moduleHost(machine, HatchRole.MUFFLER);
        } catch (Throwable t) {
            PEDiagnostics.note("PeGtRecipeInputMixin.pe$host", t);
            return null;
        }
    }

    // 骨架期这里曾有一个包级 static 的 pe$refundOf 参考方法，已删除：
    // Mixin 类里**任何非 private 的 static 方法都会被当作"要注入目标类的方法"**，目标类没有该签名时
    // 直接抛 InvalidMixinException（运行时才发现，build 与 javap 都验不出来）——实机崩溃就是这么来的。
    // 返还算法现在只有一处实现：PeMufflerRefund.pe$refund，调用点在本模组的方块侧（pe$onInputsConsumed）。
}
