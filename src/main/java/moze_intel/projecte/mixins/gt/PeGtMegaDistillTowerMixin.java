package moze_intel.projecte.mixins.ae2;

import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.MultiblockTooltipBuilder;
import bartworks.common.tileentities.multis.mega.MTEMegaDistillTower;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.HatchRoles;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PEDiagnostics;
import moze_intel.projecte.integration.gt.PeLayeredFluidOverflow;
import moze_intel.projecte.integration.gt.PeLayeredOutputHatchAdder;
import moze_intel.projecte.integration.gt.PeStructureWaiver;

/**
 * The per-host patch of role 5 ({@link HatchRole#ME_OUTPUT_HATCH}) on bartworks' mega distillation tower
 * ({@code MTEMegaDistillTower.java:61}).
 *
 * <p><b>Target: {@code MTEMegaDistillTower.addLayerOutputHatch} ({@code MTEMegaDistillTower.java:207-214}).</b> Two
 * callers, one method: the layer element {@code 'l'} ({@code :138-145}, {@code OutputHatch.withCount(:201-205)
 * .withAdder(MTEMegaDistillTower::addLayerOutputHatch)} at {@code :70-72}) and the top element {@code 'c'}, whose
 * check-only lambda calls {@code t.addLayerOutputHatch(entity, CASING_INDEX)} <b>directly</b> ({@code :162}). That second
 * caller is what makes this host different from the GregTech tower: the top centre does not go through GT's
 * {@code addOutputToMachineList} at all, so no collector patch could reach it - and once the injection sits on the adder,
 * both callers are covered by one patch.</p>
 *
 * <p><b>Why the flat list would silently void the fluid.</b> This tower reads {@code mOutputHatchesByLayer}
 * ({@code :176}) and nothing else - {@code canDumpFluidToME} ({@code :401-406}), {@code addFluidOutputs} ({@code :427-432}),
 * {@code getFluidOutputSlots} ({@code :436-437}), layer invariant ({@code :302-303}), reset ({@code :289}). A port written
 * into the inherited {@code mOutputHatches} ({@code MTEMultiBlockBase.java:198}) is never asked.</p>
 *
 * <p><b>The layer index stays the host's.</b> The injected body reads no field: {@link HatchRoles#pe$attach} hands the
 * port's tile view ({@code MTEHatchProjectEBase#pe$portTileView}) back to the shadowed adder, whose stock body grows the
 * outer list to {@code mHeight} ({@code :210}) and appends to index {@code mHeight - 1} ({@code :212-213}) after its own
 * {@code updateTexture} ({@code :211}). The recursion ends on the first line of this body, because the view's
 * {@code getMetaTileEntity()} is the port rather than an {@code MTEHatchProjectEBase}.</p>
 *
 * <p><b>Zero effect on other blocks.</b> First statement: {@code HatchRoles.pe$isProjectEHatch(tile)}. A stock
 * {@code MTEHatchOutput}, another mod's block, or a block of this mod without role 5 returns at once and the host's own
 * {@code instanceof MTEHatchOutput} answers, so a tower without a block of ours is unchanged. {@code require = 1} plus the
 * {@code @Shadow} of the bridged method mean the class fails to apply instead of applying half of itself.</p>
 *
 * <p><b>Package note.</b> The file sits in {@code mixins/gt} but declares {@code moze_intel.projecte.mixins.ae2}, the one
 * package the single loaded config can reach; registered by name in {@code AEMixinPlugin.getMixins()}.</p>
 */
@Mixin(value = MTEMegaDistillTower.class, remap = false)
public abstract class PeGtMegaDistillTowerMixin implements PeLayeredOutputHatchAdder {

    /** The host's own per-layer adder; this bridge only re-opens it. */
    @Shadow
    protected abstract boolean addLayerOutputHatch(IGregTechTileEntity aTileEntity, int aBaseCasingIndex);

    @Override
    public boolean pe$addLayeredOutputHatch(IGregTechTileEntity portView, int casing) {
        return addLayerOutputHatch(portView, casing);
    }

    /**
     * {@code MTEMegaDistillTower.addLayerOutputHatch} - full JVM descriptor. HEAD + cancellable: the stock body's
     * {@code instanceof MTEHatchOutput} can never accept this mod's block, so the slot decision has to be made here.
     */
    @Inject(method = "addLayerOutputHatch(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;I)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$collectLayerOutput(IGregTechTileEntity aTileEntity, int aBaseCasingIndex,
        CallbackInfoReturnable<Boolean> cir) {
        PEDiagnostics.mark("collect.dtLayer");
        try {
            if (!HatchRoles.pe$isProjectEHatch(aTileEntity)) return;
            final MTEHatchProjectEBase hatch = (MTEHatchProjectEBase) aTileEntity.getMetaTileEntity();
            // Only the fluid role claims a layered output slot; every other role keeps the host's own answer here.
            if (!hatch.pe$isRegistered(HatchRole.ME_OUTPUT_HATCH)) return;
            final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
            final boolean attached = HatchRoles.pe$attach(machine, aTileEntity, aBaseCasingIndex);
            HatchRoles.pe$debugCollect("dt.layer", machine, aTileEntity, HatchRole.ME_OUTPUT_HATCH, attached);
            cir.setReturnValue(attached);
        } catch (Throwable t) {
            // Callback untouched: the stock body refuses the slot, which is what this host answers without this mod.
            PEDiagnostics.note("collect.dtLayer", t);
        }
    }

    /**
     * 宿主自己的层列表，只读。<b>超出的下标要在这里找本模组角色 5 的端口</b>，不去读继承的平铺 {@code mOutputHatches}：
     * 四个蒸馏塔宿主都不保证往那张表里写（{@code PeLayeredOutputHatchAdder} 的类注释讲的就是这件事）。
     */
    @Shadow
    protected List<List<MTEHatchOutput>> mOutputHatchesByLayer;

    /**
     * <b>"下标 ≥ 层数"的流体交给本模组仓室（角色 5）</b>。注入点是
     * {@code MTEMegaDistillTower.addFluidOutputs}（{@code MTEMegaDistillTower.java:426-433}，
     * 循环界在 {@code :428}）：宿主自己的循环只走到
     * {@code min(流体数, 层数)}，而石化模块的配方带 14/15 个流体产物、塔只有 11/12 层——那几个尾部下标在宿主那里
     * <b>连 dumpFluid 都没被调用过</b>，只豁免空间检查救不回来。
     *
     * <p><b>为什么在 RETURN 上。宿主自己的循环先跑完，它已经投过 0..层数-1 的每一个下标</b>，这里只处理它走不到的尾部
     * 下标，所以不可能重复投递（{@code PeLayeredFluidOverflow.extras} 是这条规则的唯一实现点，带单元测试）。
     * 层数够时整个注入体是一次整数比较；层列表里扫不到开着角色 5 的端口时原样返回——流体仍按宿主今天的行为被丢弃，
     * 一个字节都没改。</p>
     */
    @Inject(method = "addFluidOutputs([Lnet/minecraftforge/fluids/FluidStack;)V", at = @At("RETURN"), require = 1)
    private void pe$deliverOverflowFluids(FluidStack[] outputFluids, CallbackInfo ci) {
        PeLayeredFluidOverflow.deliver(outputFluids, mOutputHatchesByLayer);
    }

    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────
    // 结构豁免（分片 S3，站点 11，LAYERED）：超级蒸馏塔的"每层必须有输出仓"要求，在超级仓室挂着时不再生效。
    //
    // 站点（Temp/w3/gtfull/bartworks/common/tileentities/multis/mega/MTEMegaDistillTower.java，行号已复核、与
    // sites.md 一致、未漂）——checkMachine（源码 :287 起）逐层循环里的那一句，源码 :302-303：
    //     if (this.mOutputHatchesByLayer.size() < this.mHeight
    //         || this.mOutputHatchesByLayer.get(this.mHeight - 1).isEmpty())
    //         // layer without output hatch
    //         return false;
    //
    // 只豁免 `||` 右边那半（isEmpty）。左边 `size() < mHeight` 不豁免——它是"层表里确实有这一层"的下标保护，
    // 去掉之后 get(mHeight-1) 可能越界抛 IndexOutOfBoundsException；而它也不是数量要求，不在本分片口径内。
    //
    // 为什么不需要 ordinal 之外的选择：javap -p -c 实测 checkMachine 里
    //   invokeinterface java/util/List.size()I    :77   （左边那半，未注入）
    //   invokeinterface java/util/List.isEmpty()Z :107  ← 本次唯一注入点（ordinal 0）
    //   invokevirtual java/util/ArrayList.size()I :181  （另一个 target，与本类无关）
    // 本方法里 Ljava/util/List;isEmpty()Z 只出现这一次，ordinal 0 是它唯一的编号。注意 owner 是 java/util/List
    // （字段 :176 声明为 List<List<MTEHatchOutput>>，.get(i) 的静态类型是 List），不是 ArrayList——所以 target 写
    // List 而不是 ArrayList，这点与上面十个 EXACT 站点不同。
    //
    // 门卫第一行，未豁免时原答案一个字节都不变：
    //     PeStructureWaiver.pe$waived(machine) ? false : layerHatches.isEmpty()
    // 即 PeGtOutputSpaceBypassMixin:43-52 的 "A || stock()" 短路在"返回 boolean"时的等价写法：门卫为假时原样返回
    // 宿主自己的 isEmpty() 结果（一个字节都没变），为真时返回 false，于是 :302 的 `||` 短路掉、不再 return false。
    // 这里不改写层表、不往任何层塞假仓室——"每层都要有输出仓"这条要求只是不再生效，塔上该层的产物去向由既有机制
    // （PeLayeredOutputHatchAdder / PeLayeredFluidOverflow）决定，与本类无关。
    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /** {@code MTEMegaDistillTower.java:302-303}：逐层"必须有输出仓"（LAYERED，ordinal 0）。 */
    @Redirect(method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z", ordinal = 0), require = 1)
    private boolean pe$waiveLayerOutputHatch(List<?> layerHatches) {
        return PeStructureWaiver.pe$waived((MTEMultiBlockBase) (Object) this) ? false : layerHatches.isEmpty();
    }

    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────
    // 高度上限豁免（分片 S-MEGA）：塔的结构高度天花板不再是 12，而是"不设上限"。
    //
    // 为什么塔需要更高：第 i 层只输出第 i 个流体，可用输出层槽位 = mHeight（下标 0..mHeight-1），所以
    // while (mHeight < 12) 意味着**现有上限只有 11 个槽位**。本模组的石化模块有 17 个流体产物的配方
    // （PePetrochemical.PE_MAX_FLUID_OUTPUTS = 17），而本宿主 getRecipeMap() 正是 RecipeMaps.distillationTowerRecipes
    // （源码 :249-250）——它吃这张表，需要 17 个槽位。
    //
    // 四个注入点，javap -p -c 实测（jar：GT5-Unofficial-5.09.51.482-dev.jar，
    // 类 bartworks.common.tileentities.multis.mega.MTEMegaDistillTower）：
    //   站点 1 checkMachine（源码 :298）        bipush 12 恰好 1 次，偏移 48；就是 while (this.mHeight < 12) 的界
    //   站点 2 construct（源码 :324）           bipush 12 恰好 1 次，偏移 18；getValueClamped(stackSize, 3, 12) 的 max
    //   站点 3 survivalConstruct（源码 :339）   bipush 12 恰好 1 次，偏移 67；同一句 getValueClamped 的 max
    //   站点 4 createTooltip（源码 :267）       常数序列 bipush 15,15,16,56,15,15 后紧跟 beginVariableStructureBlock
    // 本类里另有一个 lambda$static$0（结构定义 lambda）含多处 8/11/12，与本次无关：四条注入都按方法描述符限定，
    // 而且 @ModifyConstant 的 require = 1 会在方法级命中数不为 1 时让类**拒绝应用**，不是"少改一个"。
    //
    // ⚠ 站点 1 与站点 2/3 的分裂（不是笔误，两边上界方式相反）：
    //   checkMachine → pe$cap（Integer.MAX_VALUE，真正不设上限）
    //   construct / survivalConstruct → pe$buildCap（32，必须有界）
    // 判据是同一条："有没有把玩家/世界输入放大成循环次数的路径"。
    //   checkMachine 的循环是 while (mHeight < cap) { if (!checkPiece(...)) { 退出 } mHeight++; }，除了 cap 还有
    //     **checkPiece 这个天然终止条件**：塔一断就 break/跳走，循环次数永远 ≤ 实际结构高度 ≤ 世界高度。把 cap 抬到
    //     MAX_VALUE 只是把"12 层"这个天花板交给结构本身，不存在放大路径。
    //   construct / survivalConstruct 完全不同：tTotalHeight = getValueClamped(stack, 3, cap) 是
    //     **玩家在建造工具里设的 channel 值**，然后 for (i = 1; i < tTotalHeight - 1; i++) 逐层 buildPiece 一整层
    //     15×15。这里没有任何"结构不存在就停"的检查——max 的取值**就是**循环次数。若 max = Integer.MAX_VALUE，
    //     一个手滑设成 60000 的 channel 值就让建造工具去盖 6 万层、每层 225 个方块，服务端直接卡死。
    //     所以这两处必须换成一个有界的数：PE_BUILD_MAX = 32。
    // 32 怎么来的：石化配方要 17 个流体产物 → 塔至少 17 个输出层槽位；32 给到 31 层 + 顶（顶层提示在
    // y = 5×31 = 155），既覆盖 17 还留了余量给将来加产物，又不至于让顶层越出 1.7.10 的 y 0..255。
    //
    // 站点 4 为什么必须按**开关**判而不是按"这台机器挂着超级仓室"判：createTooltip 在机器构造时生成一次，那一刻
    // 塔还没成形、身上没有任何仓室，PeStructureWaiver.pe$waived 必然答 false。所以这里用 pe$displayMax，它内部
    // 读 GTHatchConfig.structureWaiver()。显示值取 255（1.7.10 世界高度上限），不是 Integer.MAX_VALUE。
    //
    // 未豁免时"一个字节都没变"：四个处理体在门卫为假时返回传入的 original。
    // ────────────────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * 站点 1 —— {@code MTEMegaDistillTower.java:298} 的 {@code while (this.mHeight < 12)}：层数上限。
     *
     * <p><b>用 {@code pe$cap}（不设上限），与站点 2/3 的 {@code pe$buildCap}（32）相反，这是刻意的。</b>这里的循环
     * 体内还有 {@code checkPiece}：塔在某一层断了就立刻结束，迭代次数天然被结构高度夹住，不存在"输入放大成循环次数"
     * 的路径，所以上限可以整个交给结构本身。分裂的完整理由见上面那段 {@code ─} 注释。</p>
     */
    @ModifyConstant(
        method = "checkMachine(Lgregtech/api/interfaces/tileentity/IGregTechTileEntity;Lnet/minecraft/item/ItemStack;)Z",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$uncapStructureHeight(int original) {
        return PeStructureWaiver.pe$cap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * 站点 2 —— {@code MTEMegaDistillTower.java:324} 的 {@code getValueClamped(stackSize, 3, 12)}：建造工具高度夹取。
     *
     * <p><b>用 {@code pe$buildCap}（32）、不用站点 1 的 {@code pe$cap}：这里必须留有界。</b>该方法是
     * {@code for (int i = 1; i < tTotalHeight - 1; i++) buildPiece(STRUCTURE_PIECE_LAYER, ...)}，而
     * {@code tTotalHeight = Math.min(max, channelData + min - 1)} 完全由<b>玩家在建造工具里设的 channel 值</b>决定——
     * 这条 {@code max} 就是循环次数本身，没有任何"结构不存在就停"的检查兜底（与 {@code checkMachine} 的
     * {@code checkPiece} 相反）。把 max 抬到 {@code Integer.MAX_VALUE} 会留下本分片唯一一条"玩家输入 → 循环次数"
     * 的放大路径：一次手滑就是数万层、每层 15×15 方块被 buildPiece 遍历。</p>
     *
     * <p><b>为什么 32 够用。</b>石化配方有 17 个流体产物，塔至少需要 17 个输出层槽位；32 让建造工具能盖到 31 层 +
     * 顶（顶层提示在 {@code y = 5 * 31 = 155}），既覆盖 17 又给将来加产物留余量，同时顶层仍在 1.7.10 的
     * {@code y 0..255} 之内。未豁免时 {@code pe$buildCap} 原样答宿主的 12。</p>
     */
    @ModifyConstant(method = "construct(Lnet/minecraft/item/ItemStack;Z)V", constant = @Constant(intValue = 12), require = 1)
    private int pe$uncapConstructHeight(int original) {
        return PeStructureWaiver.pe$buildCap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * 站点 3 —— {@code MTEMegaDistillTower.java:339} 的同一句 {@code getValueClamped(stackSize, 3, 12)}，同一循环
     * （{@code survivalBuildPiece} 版）。<b>与站点 2 用同一个 {@code pe$buildCap}：理由完全相同</b>——层数由玩家的
     * channel 值决定，{@code max} 就是逐层放置的循环次数，必须留 32 这个界。
     *
     * <p>注意 {@code :340} 的 {@code Math.min(200, elementBudget * 5)} 是<b>每 tick 放块预算</b>，不是高度界，本注入
     * 不碰它：它限制的是"一次构造调用最多放多少块"，层数放大它挡不住，所以两处都要改成 {@code pe$buildCap}。</p>
     */
    @ModifyConstant(
        method = "survivalConstruct(Lnet/minecraft/item/ItemStack;ILcom/gtnewhorizon/structurelib/structure/ISurvivalBuildEnvironment;)I",
        constant = @Constant(intValue = 12), require = 1)
    private int pe$uncapSurvivalConstructHeight(int original) {
        return PeStructureWaiver.pe$buildCap((MTEMultiBlockBase) (Object) this, original);
    }

    /**
     * 站点 4 —— {@code MTEMegaDistillTower.java:267} 的
     * {@code .beginVariableStructureBlock(15, 15, 16, 56, 15, 15, true)}：tooltip 的高度提示。
     *
     * <p>本宿主不是 3..12：minY = 16、maxY = 56（层距 5 格，{@code checkPiece(STRUCTURE_PIECE_LAYER, 7, mHeight * 5, 0)}）。
     * 只换 {@code maxY}（原值 56），{@code minY = 16} 原样传回。</p>
     */
    @Redirect(
        method = "createTooltip()Lgregtech/api/util/MultiblockTooltipBuilder;",
        at = @At(value = "INVOKE",
            target = "Lgregtech/api/util/MultiblockTooltipBuilder;beginVariableStructureBlock(IIIIIIZ)Lgregtech/api/util/MultiblockTooltipBuilder;"),
        require = 1)
    private MultiblockTooltipBuilder pe$widenTooltipHeight(MultiblockTooltipBuilder builder, int minX, int maxX, int minY,
        int maxY, int minZ, int maxZ, boolean allowSub) {
        return builder.beginVariableStructureBlock(minX, maxX, minY, PeStructureWaiver.pe$displayMax(maxY), minZ, maxZ,
            allowSub);
    }
}
