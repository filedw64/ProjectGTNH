package moze_intel.projecte.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.MTEHatchProjectEBase;
import moze_intel.projecte.integration.gt.PeBigParallel;
import tectech.thing.metaTileEntity.multi.MTEEyeOfHarmony;

/** Overrides local calculation results, never the globally shared planet recipes. */
@Mixin(value = MTEEyeOfHarmony.class, remap = false)
public abstract class PeGtHarmonyModuleMixin {
    /**
     * The copies this completion actually made, {@code MTEEyeOfHarmony.java:1196}.
     *
     * <p>GT multiplies it into every output amount before either injection below is reached
     * ({@code :1383}, {@code stackSize *= yield * successfulParallelAmount}), so this is the only place the factor
     * can be recovered - and the {@code AMPLIFY_FIRST} order cannot be paid without it.
     *
     * <p><b>Why this field and not {@code parallelAmount}.</b> The two are not interchangeable: a chance-based
     * planet that succeeded on only some of its attempts leaves {@code successfulParallelAmount} below the requested
     * {@code parallelAmount} ({@code :1445}, {@code failedParallelAmount = parallelAmount - successfulParallelAmount}),
     * and the outputs were multiplied by the successful one. Reading the requested count would divide by a number the
     * amounts were never multiplied with, and the division would then fall back on every such batch.
     *
     * <p>A {@code @Shadow} of a private field is the whole bridge: this class already targets
     * {@link MTEEyeOfHarmony}, so no accessor interface is needed.
     */
    @Shadow private long successfulParallelAmount;

    /**
     * 本次配方实际用的成功率（{@code MTEEyeOfHarmony.java:1439}）。
     *
     * <p>{@code :1352} 写进去的是 {@code recipeChanceCalculator()} 的返回值，而那个方法的 RETURN 已经被
     * {@link #pe$chance} 接成角色 21/23 交上来的数——所以这里读到的就是"这台机器这一批真正用的成功率"，
     * 不是配方自带的那个。这个名字在整个 TecTech 树里只有 {@code MTEEyeOfHarmony} 一处声明，{@code @Shadow} 不会歧义。</p>
     */
    @Shadow private double successChance;

    /** 配方的火箭等级（{@code MTEEyeOfHarmony.java:1442}）：时空公式的指数就是它 +1（{@code :1451}）。 */
    @Shadow private long currentRecipeRocketTier;

    /**
     * 本次配方的流体产物表（{@code MTEEyeOfHarmony.java:780}）。
     *
     * <p>类型是 {@code List<FluidStackLong>} 而不是 {@code ArrayList}：字段声明就是 {@code List}，
     * {@code :1522-1523} 换表时赋的也是 {@code new ArrayList<>()}。</p>
     */
    @Shadow private java.util.List<tectech.util.FluidStackLong> outputFluids;

    @Inject(method = "outputItemToAENetwork", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$item(net.minecraft.item.ItemStack item, long amount,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        if (item == null || amount <= 0 || machine.mOutputBusses.isEmpty()) return;
        final Object bus = machine.mOutputBusses.get(0);
        final moze_intel.projecte.integration.gt.PeSpectralRule rule =
            moze_intel.projecte.integration.gt.PeCelestialModules.spectralRule(machine);
        final java.math.BigInteger quantity = moze_intel.projecte.integration.gt.PeSpectralOutputs.amplifiedExact(
            java.math.BigInteger.valueOf(amount), rule, pe$harmonyParallel(machine, rule));
        final boolean stored;
        if (bus instanceof moze_intel.projecte.integration.gt.MTEHatchCelestialOutputPort) {
            stored = ((moze_intel.projecte.integration.gt.MTEHatchCelestialOutputPort) bus).pe$storeBulk(item, quantity);
        } else if (bus instanceof moze_intel.projecte.integration.gt.MTEHatchProjectEBase) {
            stored = ((moze_intel.projecte.integration.gt.MTEHatchProjectEBase) bus).pe$storeBulk(item, quantity);
        } else return;
        if (stored) callback.cancel();
    }

    @Inject(method = "outputFluidToAENetwork", at = @At("HEAD"), cancellable = true, require = 1)
    private void pe$fluid(net.minecraftforge.fluids.FluidStack fluid, long amount,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        if (machine.mOutputHatches.size() >= 1
            && machine.mOutputHatches.get(0) instanceof moze_intel.projecte.integration.gt.MTEHatchOutputMEPort) {
            final moze_intel.projecte.integration.gt.MTEHatchOutputMEPort port =
                (moze_intel.projecte.integration.gt.MTEHatchOutputMEPort) machine.mOutputHatches.get(0);
            final moze_intel.projecte.integration.gt.PeSpectralRule rule =
                moze_intel.projecte.integration.gt.PeCelestialModules.spectralRule(machine);
            if (moze_intel.projecte.integration.gt.PeSpectralOutputs.depositExact(amount, rule,
                pe$harmonyParallel(machine, rule),
                quantity -> port.pe$storeBulk(fluid, quantity))) callback.cancel();
        }
    }

    /**
     * The copies this completion made, or {@code 0} when the order in force does not need them.
     *
     * <p>Both injections feed an amount GT already multiplied by the count, so the {@code AMPLIFY_FIRST} order can
     * divide it back out exactly. The historical order needs no count at all and asks for none, which is why the
     * field is not read on that path.
     *
     * <p>A count of zero or below means this completion has not set one yet; that is paid as
     * {@link moze_intel.projecte.integration.gt.MTEHatchProjectEBase#PE_SPECTRAL_PARALLEL_FIRST} and reported once per
     * machine by {@code PeSpectralOutputs.pe$needParallel}, which owns that decision for every boundary - never
     * silently, because a switch that looks broken is worse than a log line. The rule is passed in rather than looked up
     * again, so the two injections above arbitrate once per call instead of twice.
     */
    private long pe$harmonyParallel(MTEMultiBlockBase machine,
        moze_intel.projecte.integration.gt.PeSpectralRule rule) {
        return moze_intel.projecte.integration.gt.PeSpectralOutputs.pe$needParallel(rule, successfulParallelAmount, machine);
    }

    @Inject(method = "recipeChanceCalculator()D", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$chance(CallbackInfoReturnable<Double> result) {
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        if (PeBigParallel.moduleHost(machine, HatchRole.MULTIVERSE_COLLAPSE) != null) result.setReturnValue(1d);
        else {
            final moze_intel.projecte.integration.gt.MTEHatchProjectEBase hatch =
                PeBigParallel.moduleHost(machine, HatchRole.BOUNDLESS_HARMONY);
            if (hatch != null) result.setReturnValue(hatch.pe$harmonyChance());
        }
    }

    @Inject(method = "recipeProcessTimeCalculator(JJ)I", at = @At("RETURN"), cancellable = true, require = 1)
    private void pe$time(long time, long casing, CallbackInfoReturnable<Integer> result) {
        final moze_intel.projecte.integration.gt.MTEHatchProjectEBase hatch =
            PeBigParallel.moduleHost((MTEMultiBlockBase) (Object) this, HatchRole.BOUNDLESS_HARMONY);
        if (hatch != null) result.setReturnValue(hatch.pe$harmonyTime());
    }

    /**
     * 无量鸿蒙仓：把"成功的那部分并行"的熔融时空补进本次产物表。
     *
     * <p><b>GT 只在失败时出时空。</b>{@code outputFailedChance}（{@code MTEEyeOfHarmony.java:1444-1451}）把
     * {@code parallelAmount - successfulParallelAmount} 那部分折算成熔融时空，整批成功时一滴都不出。
     * 角色 23 开着的时候，成功的那部分按同一公式（{@link moze_intel.projecte.integration.gt.PeHarmonySpacetime}）
     * 补一份，于是"失败部分（GT 出）+ 成功部分（这里出）"正好覆盖整批并行：配方成功或失败都有时空。</p>
     *
     * <p><b>为什么挂在 {@code outputAfterRecipe_EM} 的 HEAD。</b>GT 在同一个方法里先调 {@code outputFailedChance()}
     * （{@code :1509}，失败那一份），再用 {@code successfulParallelAmount > 0} 这个闸把 {@code outputFluids} 逐条送进
     * {@code outputFluidToAENetwork}（{@code :1511-1519}），最后把两张表换成空表（{@code :1522-1523}）。
     * 从 HEAD 往产物表里塞一条，走的就是 GT 自己那条通道：分片（{@code Integer.MAX_VALUE} 一段，{@code :1566-1574}）、
     * 第一个输出仓的取值、以及角色 27 谱分解对它的放大（{@link #pe$fluid} 的 HEAD 注入对这条同样生效），
     * 与同一批里其它流体逐条相同。自己再写一条投放路径就是同一条判定写两处，迟早有一处先漂。</p>
     *
     * <p><b>为什么塞列表而不是直接调 {@code outputFluidToAENetwork}。</b>那个方法是 {@code private}（{@code :1563}），
     * 按本模组的规矩要另开一个 {@code @Invoker} 访问器（见 {@code PeGtElementalDuplicatorAccess}）。
     * 这里根本不需要：GT 的循环本来就替我们把这一条送出去，而且它自带 {@code successfulParallelAmount > 0} 的闸
     * （{@code :1511}）——成功并行数为 0 时本条不会被送出，也就绝不会与 {@code outputFailedChance} 那一份重复。
     * 塞进去的条目活不过这个方法（{@code :1522} 立刻换表），不会进 {@code saveNBTData}（{@code :1809-1812}），
     * 也不会被任何 HUD 或第三方读到。</p>
     *
     * <p><b>角色没开时一个字节都不加。</b>第一行问 {@code moduleHost}（内部已按 {@code pe$roleEnabled} 过滤），
     * 没装无量鸿蒙仓的存档走到这里等于没有这个注入；成功率 0% 的机器拿到的量是 0，本条也不加——
     * 那是 GT 的口径，不在这里绕过。</p>
     */
    @Inject(method = "outputAfterRecipe_EM", at = @At("HEAD"), require = 1)
    private void pe$harmonySpacetime(org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        final MTEMultiBlockBase machine = (MTEMultiBlockBase) (Object) this;
        final MTEHatchProjectEBase host = PeBigParallel.moduleHost(machine, HatchRole.BOUNDLESS_HARMONY);
        if (host == null) return;
        // 开关关着就不补"成功那部分"：闸放在角色判定之后、算量之前，于是关掉它等于回到本角色装之前那条路径
        // （GT 自己那份失败时空照旧由 outputFailedChance 出，不在这里碰），连一次 amountFor 都不花。
        if (!host.pe$harmonySpacetime()) return;
        final long amount = moze_intel.projecte.integration.gt.PeHarmonySpacetime
            .amountFor(successChance, currentRecipeRocketTier, successfulParallelAmount);
        if (amount <= 0L) return;
        outputFluids.add(
            new tectech.util.FluidStackLong(gregtech.api.enums.MaterialsUEVplus.SpaceTime.getMolten(1), amount));
    }
}
