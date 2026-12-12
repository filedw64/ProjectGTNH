package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;

import net.minecraft.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeAstralOverflow;
import moze_intel.projecte.integration.gt.PeStructureWaiver;
import tectech.thing.CustomItemList;
import tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony;
import tectech.recipe.EyeOfHarmonyRecipe;

/**
 * 无量鸿蒙仓开启时，把鸿蒙之眼的星阵上限从 8637 抬到 {@link PeAstralOverflow#OVERFLOW_LIMIT}，并把并行数钳成角色 23 的
 * 精确上限。
 *
 * <p><b>五个注入点，各管一段。</b>{@code pe$prefillAstralArrays} 在 {@code processRecipe} 的 HEAD 用照抄 GT 的循环
 * 把输入总线里的星阵吸到动态上限——GT 自己的吸收循环（{@code :1249-1258}）硬停在 8637 上，不先填满字段，
 * 指数永远算不到 30；它同时把"星阵能给的指数"交回方块，面板的那一行靠它（角色 23 的并行上限）。
 * {@code pe$astralMin} 接管指数那一刀的 {@code Math.min(星阵数, 上限)}（{@code :1264}）。
 * {@code pe$capParallelAmount} 把 {@code parallelAmount = (long) powInt(2, 指数)}（{@code :1266}）改成
 * {@code min(2^指数, 上限)}——精确并行数就落在这一条上。{@code pe$euByParallelAmount} 把账单那一刀的
 * {@code powInt(2.3, 指数)}（{@code :1303}）换成按并行数插值。{@code pe$infoAstralLimit} 抬的是 HUD 上那一行
 * （{@code :1627}）。</p>
 *
 * <p><b>为什么并行数与 EU 必须成对改。</b>GT 从同一个 {@code parallelExponent} 派生出两样东西：
 * {@code parallelAmount = 2^指数}（恒星等离子体需求 {@code :1273}、产物倍率 {@code :1378}）与
 * {@code powerMultiplier = 2.3^指数}（EU 账单 {@code :1303}）。只改前者的结果是"按 2^17 的电跑 100000 并行"，
 * 只改后者是"按 100000 的电跑 2^17 并行"——两种错账都比不改更糟，所以这两条 {@code powInt} 的注入必须一起存在，
 * 而且必须都落在同一组参数上（指数 + 角色 23 的上限）。</p>
 *
 * <p><b>为什么 {@code Math.min} 要先问角色，两条 {@code powInt} 则直接兜底。</b>{@code pe$astralMin} 拿到的第二参是
 * "别人改过的上限"（EOHB 打开星阵功能时是 100000），角色没开却返回我们自己的上限，等于顺手把 EOHB 的星阵上限功能关掉；
 * 而两条 {@code powInt} 的第一参是 GT 自己传进来的底数与指数，没有第三方的手，角色关掉时重放原调用就等于没注入过。
 * {@code getInfoData} 那处没有第三方竞争（EOHB 不碰 {@code getInfoData}），才继续用 {@code @ModifyConstant}。</p>
 *
 * <p><b>为什么不会"GT 改值后静默失效"。</b>五个注入点都带 {@code require = 1}：目标方法、那条 {@code Math.min} 调用、
 * 那两条 {@code powInt} 调用或那条常量一旦消失，Mixin 在应用期就报错，而不是安静地什么都不做。</p>
 *
 * <p><b>本类不改 {@code createTooltip}。</b>它在物品注册时生成一次静态串，按角色改它会让没开无量鸿蒙的存档也看到
 * 1024184；理由与取舍写在 {@link PeAstralOverflow} 的类注释里。</p>
 */
@Mixin(value = MTEEyeOfHarmony.class, remap = false)
public abstract class PeGtEyeOfHarmonyAstralMixin {

    /** GT 的星阵存量（{@code MTEEyeOfHarmony.java:1193}）：随存档走，只有线钳取回（{@code :915-945}）会清零。 */
    @Shadow private long astralArrayAmount;

    /**
     * 把 0 号输入总线里的星阵吸到动态上限。
     *
     * <p>循环逐句照抄 GT 的（{@code :1249-1258}），只把上限换成 {@link PeAstralOverflow#limitFor}：同一份"这一格是不是
     * 星阵"的判定（{@code CustomItemList.astralArrayFabricator}）、同一个 {@code stackSize -= insertAmount}
     * （GT 也把 0 数量的堆留在槽里，不清槽）。填满之后 GT 自己的循环在第一次判断就 break，所以一件物品不会被吸两次。</p>
     *
     * <p>{@code CustomItemList.astralArrayFabricator.get(1)} 提到了循环外：GT 每格调一次，它每次返回一个新
     * {@code ItemStack}，而判定只看物品与损伤值，提出来不改变语义、只少几次分配。</p>
     *
     * <p>角色没开时第一行就返回，GT 自己的循环就是原生行为——这条 HEAD 注入在那种存档里等于不存在。</p>
     */
    @Inject(method = "processRecipe", at = @At("HEAD"), require = 1)
    private void pe$prefillAstralArrays(EyeOfHarmonyRecipe recipe, CallbackInfoReturnable<CheckRecipeResult> callback) {
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        final long limit = PeAstralOverflow.limitFor(machine);
        if (limit == PeAstralOverflow.NATIVE_LIMIT) return;
        if (machine.mInputBusses.isEmpty()) return;
        final ItemStack astralArray = CustomItemList.astralArrayFabricator.get(1);
        for (ItemStack itemStack : machine.mInputBusses.get(0)
            .getRealInventory()) {
            if (astralArrayAmount >= limit) break;
            if (itemStack == null || !itemStack.isItemEqual(astralArray)) continue;
            final long insertAmount = Math.min(itemStack.stackSize, limit - astralArrayAmount);
            astralArrayAmount += insertAmount;
            itemStack.stackSize -= insertAmount;
        }
        // <b>Reported from here and not from the clamp below</b>: the formula only runs while there are arrays, so an
        // emptied block would never reach the clamp and the panel would keep printing the exponent of arrays the block no
        // longer holds. This is the last point where the count GT is about to use is final, and the value is the same
        // formula {@code PeAstralOverflow#exponentFor} already reproduces bit for bit (:1262-1264, test covered).
        final MTEHatchProjectEBase host = PeAstralOverflow.harmonyHost(machine);
        if (host != null) {
            host.pe$noteParallelExponent(
                astralArrayAmount == 0 ? 0L : PeAstralOverflow.exponentFor(Math.min(astralArrayAmount, limit)));
        }
    }

    /**
     * 指数计算里的 {@code Math.min(星阵数, 上限)}（{@code :1264}，字节码偏移 213）。
     *
     * <p>{@code ordinal = 1} 不是猜的：同一个方法里有两个 {@code Math.min(JJ)J}，先出现的是吸收循环里那个
     * {@code Math.min(stackSize, 上限 - 星阵数)}（偏移 156），后出现的才是指数那一刀，{@code ldc2_w 8637} 就在它前面
     * 两条指令。{@code javap -p -c} 的输出把两处都点名成 {@code invokestatic java/lang/Math.min:(JJ)J}，
     * 顺序就是这里写的顺序。</p>
     *
     * <p>角色没开时返回 {@code Math.min(amount, nativeLimit)}，即 EOHB 或别的邻居改过的上限照样生效；
     * 角色开了才换成动态上限，所以两边的功能叠加而不是互相覆盖。</p>
     */
    @Redirect(method = "processRecipe", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(JJ)J", ordinal = 1),
        require = 1)
    private long pe$astralMin(long amount, long nativeLimit) {
        final long limit = PeAstralOverflow.limitFor((MTEMultiBlockBase) (Object) this);
        return limit == PeAstralOverflow.NATIVE_LIMIT ? Math.min(amount, nativeLimit) : Math.min(amount, limit);
    }

    /**
     * 并行数那一刀：{@code parallelAmount = (long) GTUtility.powInt(2, parallelExponent)}（{@code :1266}，偏移 235）。
     *
     * <p><b>{@code ordinal = 0} 的依据。</b>{@code javap -p -c} 在 {@code processRecipe} 里只找得到三条
     * {@code invokestatic gregtech/api/util/GTUtility.powInt:(DJ)D}，按字节码偏移排：
     * 偏移 235 {@code powInt(2.0d, parallelExponent)} → 写 {@code parallelAmount}；
     * 偏移 390 {@code powInt(2.3d, parallelExponent)} → {@code Math.max(1, ...)} 写 {@code powerMultiplier}；
     * 偏移 454 {@code powInt(4.0d, currentCircuitMultiplier)} → 启动电的电路倍率。
     * 前两条就是本类要改的两处，第三条（{@code :1313}）与本功能无关，所以这里只用 0 与 1，绝不碰 2。</p>
     *
     * <p>返回 {@code min(2^指数, 上限)}：上限 ≤ 2^30 装得进 {@code int}，GT 在这条指令之后立刻 {@code d2l}，
     * 所以返回 {@code double} 是精确的，走一趟浮点不丢低位。这里重算 {@code 2^指数} 而不是读 {@code parallelAmount} 字段：
     * 字段在 {@code astralArrayAmount == 0} 那条支路上是 1，而 GT 那一支的指数仍是 1，重算才让"上限没压到"
     * 的机器与本类存在之前逐位一致。</p>
     *
     * <p>角色没开时直接返回 {@code GTUtility.powInt(base, exponent)}，就是原调用的参数原样重放。不写"等价表达式"
     * （{@code Math.pow} 之类）：{@code powInt} 是平方乘方、底数为 2 时直接从指数位拼出 {@code double}
     * （{@code GTUtility.java:4733}），等价表达式在浮点上并不等价，兜底一旦有偏差，一个没装鸿蒙仓的存档也会漂。</p>
     */
    @Redirect(method = "processRecipe", at = @At(value = "INVOKE", target = "Lgregtech/api/util/GTUtility;powInt(DJ)D", ordinal = 0),
        require = 1)
    private double pe$capParallelAmount(double base, long exponent) {
        final MTEHatchProjectEBase host = PeAstralOverflow.harmonyHost((MTEMultiBlockBase) (Object) this);
        if (host == null) return GTUtility.powInt(base, exponent);
        return (double) PeAstralOverflow
            .cappedParallel((long) GTUtility.powInt(base, exponent), host.pe$harmonyParallel());
    }

    /**
     * EU 倍率那一刀：{@code powerMultiplier = Math.max(1, GTUtility.powInt(2.3, parallelExponent))}
     * （{@code :1303}，偏移 390，同一个描述符的 {@code ordinal = 1}）。
     *
     * <p><b>为什么这里要跟着改。</b>并行数被上一处改成精确值之后，指数已经不再是 {@code log2(parallel)}：
     * 上限 100000 的机器跑 100000 并行，而指数仍是 21，照 GT 原式会收 2.3^21 ≈ 3.5e7 倍——玩家为 2097152 并行付钱，
     * 却只跑 100000。按 {@code 2.3^log2(并行数)} 收费才是同一个量：指数是 2 的幂时 {@code log2(2^k) = k}，
     * 与 GT 原式逐位一致；不是 2 的幂时按对数插值，两头都不多不少。</p>
     *
     * <p>并行数同样从参数重算（{@code min(2^指数, 上限)}），而不是读 {@code parallelAmount} 字段：两个注入点因此
     * 各自都不依赖对方的执行结果，{@code require = 1} 又保证它们同时存在，面板那三个数与账单读的是同一条规则。</p>
     *
     * <p>角色没开时直接返回 {@code GTUtility.powInt(base, exponent)}——原调用的参数，一个字节都不改。</p>
     */
    @Redirect(method = "processRecipe", at = @At(value = "INVOKE", target = "Lgregtech/api/util/GTUtility;powInt(DJ)D", ordinal = 1),
        require = 1)
    private double pe$euByParallelAmount(double base, long exponent) {
        final MTEHatchProjectEBase host = PeAstralOverflow.harmonyHost((MTEMultiBlockBase) (Object) this);
        if (host == null) return GTUtility.powInt(base, exponent);
        final long parallel = PeAstralOverflow
            .cappedParallel((long) GTUtility.powInt(2.0d, exponent), host.pe$harmonyParallel());
        return PeAstralOverflow.euMultiplier(parallel);
    }

    /**
     * HUD 上那一行"星阵数 / 上限"（{@code :1627}）。
     *
     * <p>这里仍然是常量替换：EOHB 不碰 {@code getInfoData}，没有第二个 handler 抢这条 {@code ldc2_w}。
     * 角色没开时返回原值，等于没有注入。</p>
     */
    @ModifyConstant(method = "getInfoData", constant = @Constant(longValue = 8637L), require = 1)
    private long pe$infoAstralLimit(long original) {
        final long limit = PeAstralOverflow.limitFor((MTEMultiBlockBase) (Object) this);
        return limit == PeAstralOverflow.NATIVE_LIMIT ? original : limit;
    }

    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────
    // 结构豁免（分片 S3，站点 1 / 11 里的 #1）：鸿蒙之眼的多方块"仓室数量"强制要求，在超级仓室挂着时不再生效。
    //
    // 站点（Temp/w3/gtfull/tectech/thing/metaTileEntity/multi/MTEEyeOfHarmony.java，行号已复核、与
    // Temp/waiver/sites.md 的 S3 表逐行一致、未漂）：全部写在 checkMachine_EM 里（源码 :863 起）——
    //   :881  if (mOutputBusses.size() != 1)  return false;   → 豁免
    //   :892  if (mOutputHatches.size() != 1) return false;   → 豁免
    //   :903  if (mInputBusses.size() != 1)   return false;   → 豁免
    //   :924  return mInputHatches.size() == 2;               → 豁免
    //
    // 不动的部分（用户明令）：:883 / :895 / :905 的 instanceof 是"这一格必须是 ME 总线/ME 仓、且不能是 ME 输入总线"的
    // 类型要求，不是数量要求；:911-923 的「Make sure there are no energy hatches」块读 mEnergyHatches /
    // mExoticEnergyHatches 的 isEmpty()，是禁止型要求。本类只 redirect ArrayList.size()，上面两族一个字都不碰
    // （mExoticEnergyHatches 的静态类型是 java/util/List，字节码走 invokeinterface List.isEmpty()，连 target 都不匹配）。
    //
    // 为什么是这四个 ordinal：javap -p -c 实测 checkMachine_EM 里 Ljava/util/ArrayList;size()I 恰好出现四次，顺序为
    // :47  mOutputBusses     → ordinal 0
    // :76  mOutputHatches    → ordinal 1
    // :105 mInputBusses      → ordinal 2
    // :160 mInputHatches     → ordinal 3
    // （mDualInputHatches 与 mEnergyHatches 的调用是 ArrayList.isEmpty()，另一个 target；mOutputBusses/mOutputHatches/
    // mInputBusses 的第二次 getfield 后面跟的是 ArrayList.get(I)，不产生 size()。）
    //
    // "计数在 check 过程中被重建"这个风险——已按字节码逐条排除：checkMachine_EM 里没有任何 clear() 调用
    // （没有 invokevirtual ArrayList.clear，也没有 invokeinterface List.clear）。四个 size() 全部读在方法开头的
    // structureCheck_EM(:23) 之后，也就是结构方块遍历已经把这四张表填完之后；:160 的那次更是 return 表达式本身。
    // 所以拦的是最终比对，不是中间态。宿主在别处（例如 onPostTick）对 mEnergyHatches 的重建与本方法无关，本类也不碰
    // 能源仓族。
    //
    // 门卫第一行，未豁免时原答案一个字节都不变：注入体是
    //     PeStructureWaiver.pe$waived(machine) ? <豁免值> : list.size()
    // 这是 PeGtOutputSpaceBypassMixin:43-52 的 "A || stock()" 短路在"返回值是 int 而不是 boolean"时的等价写法——门卫
    // 为假时右边原样调用 size()（不伪造数据、不改写列表），为真时右边连求值都不发生。
    //
    // 豁免值：#1/#2/#3 三条原文是"必须恰好 1 个"，给 1（1 != 1 为假 → 不再 return false）；#4 的原文是"必须恰好 2 个"
    // （:924 return mInputHatches.size() == 2），给 2——给 1 会让 1 == 2 仍为假、豁免完全不生效，这是本站点唯一不能
    // 用 1 的地方。
    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /** {@code MTEEyeOfHarmony.java:881}：输出总线必须恰好 1 个（ordinal 0）。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 0), require = 1)
    private int pe$waiveOutputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTEEyeOfHarmony.java:892}：输出仓必须恰好 1 个（ordinal 1）。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 1), require = 1)
    private int pe$waiveOutputHatchCount(ArrayList<?> hatches) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : hatches.size();
    }

    /** {@code MTEEyeOfHarmony.java:903}：输入总线必须恰好 1 个（ordinal 2）。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 2), require = 1)
    private int pe$waiveInputBusCount(ArrayList<?> busses) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 1 : busses.size();
    }

    /** {@code MTEEyeOfHarmony.java:924}：输入仓必须恰好 2 个（ordinal 3）。 */
    @Redirect(method = "checkMachine_EM(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;size()I", ordinal = 3), require = 1)
    private int pe$waiveInputHatchCount(ArrayList<?> hatches) {
        // 原文是 "== 2"（不是 "== 1"），所以豁免值必须是 2：给 1 会让 1 == 2 仍为假，豁免等于没打。
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? 2 : hatches.size();
    }
}
