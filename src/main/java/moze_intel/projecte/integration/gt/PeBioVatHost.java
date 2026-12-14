package moze_intel.projecte.integration.gt;

import java.util.List;
import java.util.function.BiPredicate;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import bartworks.API.recipe.BartWorksRecipeMaps;
import gregtech.api.enums.GTValues;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.ParallelHelper;

/**
 * <b>宿主侧的全部决策，收在一处。</b>仓室 61「人造生物圈」（{@link PeBioVatMode#BIOSPHERE}）与仓室 62「天国计划」
 * （{@link PeBioVatMode#HEAVEN}）对"正在执行细菌培养缸配方的机器"做的四件事——放射量、输入倍率、输出倍率、物品扣料——
 * 在这里各有一个唯一答案；注入侧只负责在正确的时刻问一句、把答案写到 GT 的字段上，四份注入因此不会各自长出一份 1001。
 *
 * <p><b>判据是配方表，不是类名。</b>{@link #resolve} 的第一道门是
 * {@code machine.getRecipeMap() == BartWorksRecipeMaps.bacterialVatRecipes}，第二道门是"这台机器的结构里有没有本模组的
 * 仓室"（{@link PeBigParallel#pe$allHatches}，由 {@code HatchRoles.pe$attach} 在每次结构检查时登记）。两条都不成立的机器
 * 拿到 {@link Snapshot#NONE}，注入体在第一个语句就返回，原逻辑一行不改。</p>
 *
 * <p><b>本类当前覆盖两台宿主。</b>GTNH 2.8.4 里 {@code getRecipeMap()} 会返回这张表的机器只有两台：BartWorks 自己的
 * {@code MTEBioVat}（{@code MTEBioVat.java:221}）与 TwistSpaceTechnology 的 {@code TST_BiosphereIII}
 * （其 {@code getRecipeMap()} 的 {@code machineMode} 0/1 两支）。后者其余两支返回 {@code brewingRecipes} /
 * {@code fermentingRecipes}，所以同一台机器切到那两档时 {@link #resolve} 返回 {@link Snapshot#NONE}——仓室的四行不参与
 * 机器模式仲裁，只看"这一档跑的是不是培养缸的表"。</p>
 *
 * <p><b>倍率上限 1001 的出处。</b>{@code bartworks/common/configs/Configuration.java:67}
 * {@code bioVatMaxParallelBonus = 1_000}，原生 {@code calcMod} 把它钳在 {@code 1..1000}，倍率 = {@code calcMod + 1}，
 * 于是最大 1001。{@link #MAX_MULTIPLIER} 就是那个 {@code bioVatMaxParallelBonus + 1}，两台宿主的 {@code calcMod} 读的是
 * 同一份配置（{@code MTEBioVat.java:241}、{@code TST_BiosphereIII.calcMod} 的字节码同样读
 * {@code Configuration$Multiblocks.bioVatMaxParallelBonus}），所以这个口径对两台都成立。</p>
 *
 * <p><b>没有共享配方对象被写过。</b>倍率永远写在 {@code recipe.copy()} 上（{@link #multipliedCopy}），
 * {@code BartWorksRecipeMaps.bacterialVatRecipes} 里的缓存对象一个字节都不动；{@link #scaledFluids} 是纯算术，与 GT 无关，
 * 由 {@code PeBioVatHostTest} 逐条钉住。</p>
 */
public final class PeBioVatHost {

    /**
     * 倍率上限：{@code Configuration.Multiblocks.bioVatMaxParallelBonus + 1}，即原生培养缸能给出的最大倍率。
     * 两台宿主的 {@code calcMod} 都钳在同一份配置上（见类注释）。
     */
    public static final int MAX_MULTIPLIER = 1001;

    private static final ItemStack[] NO_CULTURES = new ItemStack[0];

    private PeBioVatHost() {}

    // ---------------------------------------------------------------- 这台机器现在是什么

    /**
     * 一台机器此刻的答案：模式 + 模块恒定给出的 sievert + 天国计划的虚拟培养皿。不可变，{@link #resolve} 每次重建一份，
     * 所以它不会在两次配方检查之间"记住"一个已经被玩家关掉的模式。
     */
    public static final class Snapshot {

        /** 没有本模组仓室，或这台机器这一档跑的不是培养缸的表：注入体见它就直接走原逻辑。 */
        public static final Snapshot NONE = new Snapshot(PeBioVatMode.NONE, 0, NO_CULTURES);

        private final PeBioVatMode mode;
        private final int sievert;
        private final ItemStack[] cultures;

        private Snapshot(PeBioVatMode mode, int sievert, ItemStack[] cultures) {
            this.mode = mode;
            this.sievert = sievert;
            this.cultures = cultures;
        }

        public PeBioVatMode mode() {
            return mode;
        }

        /** 生物圈的恒定放射量；只有 {@link #isBiosphere} 时有意义，其余模式是 0。 */
        public int sievert() {
            return sievert;
        }

        /**
         * 天国计划的虚拟培养皿，空格为 {@code null}；只有 {@link #isHeaven} 时非空。
         *
         * <p><b>长度不是契约的一部分。</b>天界方块给的是长度恒 4（空格 null）的数组，红物质方块给的却是<b>长度 0</b>的数组
         * ——它那一行没有虚拟格，只有控制器槽。所以本数组只许按 {@link #mode()} 先判模式、再按实际长度遍历，宿主侧的每一处
         * 消费（{@link #cultureCandidates}、{@link #cultureMatches}、mixin 里的检索循环）都不按下标取、也都不假定长度 4。</p>
         */
        public ItemStack[] cultures() {
            return cultures;
        }

        public boolean isNone() {
            return mode == PeBioVatMode.NONE;
        }

        public boolean isBiosphere() {
            return mode == PeBioVatMode.BIOSPHERE;
        }

        public boolean isHeaven() {
            return mode == PeBioVatMode.HEAVEN;
        }

        public boolean isActive() {
            return mode != PeBioVatMode.NONE;
        }
    }

    /**
     * 这台机器此刻的答案。两条门都必须成立：跑的是培养缸的表，且结构里有本模组的仓室。
     *
     * <p><b>为什么先问配方表。</b>{@code getRecipeMap()} 是一次虚调用，而 {@link PeBigParallel#pe$allHatches} 要复制一份
     * 列表并对每个方块做 {@code isValid()}——配方检查与 {@code onPostTick} 都在热路径上，用一条虚调用挡掉"这台机器跟培养缸
     * 毫无关系"的绝大多数情况，剩下只有真正的宿主才付那份开销。</p>
     */
    public static Snapshot resolve(IVoidable machine) {
        if (!(machine instanceof MTEMultiBlockBase)) return Snapshot.NONE;
        final MTEMultiBlockBase host = (MTEMultiBlockBase) machine;
        if (host.getRecipeMap() != BartWorksRecipeMaps.bacterialVatRecipes) return Snapshot.NONE;
        return resolveHost(host);
    }

    /**
     * 已经确认是培养缸宿主之后的答案：把结构里所有本模组仓室的模式折成一个，并取走对应的两个参数。
     *
     * <p>仲裁只有一处实现——{@link PeBioVatMode#strongest}（{@code PeBioVatMode.java:21}）；本方法只负责把结构里的每一个
     * 答案折进去，所以两块同场时天国计划压过生物圈，不需要两块互相找到对方。sievert 取自报告 {@code BIOSPHERE} 的那一块，
     * 培养皿取自报告 {@code HEAVEN} 的那一块——两个参数各属于一个模式，输赢由 {@code strongest} 决定。</p>
     */
    public static Snapshot resolveHost(MTEMultiBlockBase host) {
        if (host == null) return Snapshot.NONE;
        final List<MTEHatchProjectEBase> all = PeBigParallel.pe$allHatches(host);
        if (all.isEmpty()) return Snapshot.NONE;

        PeBioVatMode mode = PeBioVatMode.NONE;
        int sievert = 0;
        ItemStack[] cultures = NO_CULTURES;
        for (int i = 0, size = all.size(); i < size; i++) {
            final MTEHatchProjectEBase hatch = all.get(i);
            if (!(hatch instanceof PeBioVatModule)) continue;
            final PeBioVatModule module = (PeBioVatModule) hatch;
            final PeBioVatMode answer = module.pe$bioVatMode();
            if (answer == null) continue;
            if (answer == PeBioVatMode.BIOSPHERE) sievert = module.pe$bioVatSievert();
            else if (answer == PeBioVatMode.HEAVEN) {
                final ItemStack[] dishes = module.pe$bioVatCultures();
                cultures = dishes == null ? NO_CULTURES : dishes;
            }
            mode = PeBioVatMode.strongest(mode, answer);
        }
        if (mode == PeBioVatMode.NONE) return Snapshot.NONE;
        // 赢家若不是给出这个参数的那一块，就不能把输家的参数一路带着：HEAVEN 没有放射量要求。
        if (mode == PeBioVatMode.HEAVEN) sievert = 0;
        return new Snapshot(mode, sievert, cultures);
    }

    // ---------------------------------------------------------------- 倍率算术

    /** 输入流体这一侧的倍率：生物圈 1001，天国计划 1（它只放大产出）。 */
    public static int inputFactor(PeBioVatMode mode) {
        return mode == PeBioVatMode.BIOSPHERE ? MAX_MULTIPLIER : 1;
    }

    /** 输出流体这一侧的倍率：两种模式都是 1001，{@link PeBioVatMode#NONE} 是 1。 */
    public static int outputFactor(PeBioVatMode mode) {
        return mode == PeBioVatMode.NONE ? 1 : MAX_MULTIPLIER;
    }

    /**
     * {@code base × factor}，超出 {@code int} 时装到 {@link Integer#MAX_VALUE}。
     *
     * <p>配方量本身已经可以很大（{@code mFluidInputs[0].amount} 是 {@code int}），再乘 1001 会溢出成负数；一旦负数进了
     * {@code amount}，{@code ParallelHelper} 会把它当成"输入充足"，机器就会白产出。所以乘法一律升到 {@code long} 再钳。
     * {@code base <= 0} 原样返回：0 是"这一侧没有流体"，负数是调用方的 bug，两种都不该被乘法放大。</p>
     */
    public static int scaleAmount(int base, int factor) {
        if (base <= 0) return base;
        if (factor <= 1) return base;
        final long product = (long) base * (long) factor;
        return product > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) product;
    }

    /**
     * 目标倍率压到"实际付得起的倍数"，下限 1。
     *
     * <p>{@code available} 是这台机器上所有与配方输入同种的流体总量，{@code perUnit} 是一份配方要的那种流体量。
     * 不够付 1001 份时按 {@code available / perUnit} 结算，而不是停机或空转——这是任务书给的口径，也是原生培养缸
     * {@code recipeWithMultiplier}（{@code MTEBioVat.java:296-298}）的做法，区别只在原生把下限写在
     * {@code Math.max(multiplier, 1)}、这里把它写成一个具名答案。</p>
     */
    public static int payableMultiplier(int target, long available, int perUnit) {
        if (target <= 1) return 1;
        if (perUnit <= 0) return target;
        if (available <= 0) return 1;
        final long affordable = available / perUnit;
        if (affordable >= target) return target;
        return affordable <= 1 ? 1 : (int) affordable;
    }

    /** 一次结算的三个结果：输入流体量、输出流体量、以及要写回机器的"倍率"读数。 */
    public static final class Fluids {

        private final int input;
        private final int output;
        private final int multiplier;

        private Fluids(int input, int output, int multiplier) {
            this.input = input;
            this.output = output;
            this.multiplier = multiplier;
        }

        public int input() {
            return input;
        }

        public int output() {
            return output;
        }

        /** 写进机器 {@code mExpectedMultiplier} / {@code efficiency} 的读数：实际生效的输出倍率。 */
        public int multiplier() {
            return multiplier;
        }
    }

    /**
     * 两个流体侧的整份结算——纯算术，注入侧只负责把两个数写进配方副本。
     *
     * <p><b>为什么两个侧面的倍率可以不同而机器只有一个倍率读数。</b>原生把同一个 {@code multiplier} 同时乘到输入与输出
     * （{@code MTEBioVat.java:300-301}），因为原生只有"整份多跑几批"这一个概念。天国计划要求摄入 1 倍、产出 1001 倍，
     * 一份配方不再等比例放大两个侧面，所以这里分开算；机器上那个 {@code mExpectedMultiplier} 读数记的是产出侧，
     * 与它的语义（"这台机器这一炉产出多少份"）一致。</p>
     *
     * <p>{@code NONE} 原样返回，注入侧在它身上根本不会走到这里（见各 mixin 的 HEAD 判定），但保留这条支路让本方法对任意
     * 输入都是全函数，单测才能真正钉住它。</p>
     */
    public static Fluids scaledFluids(PeBioVatMode mode, int baseInput, int baseOutput, long availableInputs,
        int perUnitInput) {
        if (mode == PeBioVatMode.BIOSPHERE) {
            final int multiplier = payableMultiplier(MAX_MULTIPLIER, availableInputs, perUnitInput);
            return new Fluids(scaleAmount(baseInput, multiplier), scaleAmount(baseOutput, multiplier), multiplier);
        }
        if (mode == PeBioVatMode.HEAVEN) {
            // 摄入 1 倍：不需要付 1001 份，也就不存在"付不起"的降级。
            return new Fluids(scaleAmount(baseInput, 1), scaleAmount(baseOutput, MAX_MULTIPLIER), MAX_MULTIPLIER);
        }
        return new Fluids(baseInput, baseOutput, 1);
    }

    /**
     * 把 {@link #scaledFluids} 的结算写进一份配方副本的第一个流体输入与第一个流体输出。
     *
     * <p>只该被 {@link #multipliedCopy} 调用：那两个 {@code FluidStack} 属于 {@code recipe.copy()} 出来的对象，写它们是
     * 安全的；写共享缓存里的对象等于改掉所有机器看到的同一份配方，任务书明令禁止。</p>
     */
    private static void writeFluids(GTRecipe copy, Fluids plan) {
        final FluidStack[] inputs = copy.mFluidInputs;
        if (inputs != null && inputs.length > 0 && inputs[0] != null) inputs[0].amount = plan.input();
        final FluidStack[] outputs = copy.mFluidOutputs;
        if (outputs != null && outputs.length > 0 && outputs[0] != null) outputs[0].amount = plan.output();
    }

    /**
     * 这台机器上"与配方输入同种"的流体总量，口径与原生 {@code recipeWithMultiplier}
     * （{@code MTEBioVat.java:290-295}）逐字一致：遍历机器当前可见的输入流体，同种就累加 {@code amount}。
     *
     * <p>原生把 {@code recipe.mFluidInputs[0]} 当必然存在的对象用，这里多一层空判定：本模组的注入对"任何跑这张表的机器"
     * 生效，不能假定某台第三方宿主一定带着流体输入。</p>
     */
    public static long availableInput(FluidStack[] machineInputs, FluidStack wanted) {
        if (machineInputs == null || wanted == null) return 0L;
        long total = 0L;
        for (int i = 0, size = machineInputs.length; i < size; i++) {
            final FluidStack fluid = machineInputs[i];
            if (fluid != null && fluid.isFluidEqual(wanted)) total += fluid.amount;
        }
        return total;
    }

    /**
     * 这台机器这一炉真正要用的配方对象：一份对齐了两个流体侧倍率的 {@code copy()}。
     *
     * <p>返回 {@code null} 表示"没有可结算的第一个流体输入或第一个流体输出"——调用方此时必须放弃改写、让宿主自己的方法
     * 照原样跑完，而不是塞一份半成品副本给它。</p>
     */
    public static GTRecipe multipliedCopy(GTRecipe recipe, PeBioVatMode mode, FluidStack[] machineInputs) {
        if (recipe == null) return null;
        final FluidStack[] in = recipe.mFluidInputs;
        final FluidStack[] out = recipe.mFluidOutputs;
        if (in == null || in.length == 0 || in[0] == null) return null;
        if (out == null || out.length == 0 || out[0] == null) return null;

        final int baseInput = in[0].amount;
        final int baseOutput = out[0].amount;
        final long available = availableInput(machineInputs, in[0]);
        final Fluids plan = scaledFluids(mode, baseInput, baseOutput, available, baseInput);

        final GTRecipe copy = recipe.copy();
        writeFluids(copy, plan);
        return copy;
    }

    /** {@link #multipliedCopy} 那一炉生效的倍率读数，供注入侧写回机器的 {@code mExpectedMultiplier} / {@code efficiency}。 */
    public static int multiplierOf(GTRecipe recipe, PeBioVatMode mode, FluidStack[] machineInputs) {
        if (recipe == null) return 1;
        final FluidStack[] in = recipe.mFluidInputs;
        final FluidStack[] out = recipe.mFluidOutputs;
        if (in == null || in.length == 0 || in[0] == null) return 1;
        if (out == null || out.length == 0 || out[0] == null) return 1;
        return scaledFluids(mode, in[0].amount, out[0].amount, availableInput(machineInputs, in[0]), in[0].amount)
            .multiplier();
    }

    // ---------------------------------------------------------------- 培养皿与扣料

    /**
     * 配方要的培养皿，是不是这台机器手上有的那一个。
     *
     * <p>候选集 = 仓室 62 的四个虚拟格 ∪ 控制器槽（{@code ProcessingLogic.specialSlotItem}，培养缸在
     * {@code setupProcessingLogic} 里把它设成 {@code getControllerSlot()}，{@code MTEBioVat.java:308}）。比较用
     * {@code BWUtil::areStacksEqualOrNull} 传进来，与 GT 自己的 {@code filterFindRecipe}
     * （{@code RecipeMapBackend.java:477-478}）用的是同一个判定，所以"双方为 null"在这里和在那里是同一个答案。</p>
     *
     * <p><b>配方没写培养皿时直接放行。</b>{@code wanted == null} 是"这张配方不挑培养皿"，此时机器槽里放着什么不该成为拒绝
     * 的理由——原生之所以会拒绝，只是因为 {@code areStacksEqualOrNull(null, 非null)} 为 false 这一条副产物，不是它的意图。
     * 这一条只在小天国计划那一档被问到（生物圈不经过本方法），所以对原生机器的行为没有影响。</p>
     */
    public static <T> boolean cultureMatches(T[] dishes, T controllerSlot, T wanted, BiPredicate<T, T> same) {
        if (wanted == null) return true;
        if (same.test(wanted, controllerSlot)) return true;
        if (dishes == null) return false;
        for (int i = 0, size = dishes.length; i < size; i++) {
            if (same.test(wanted, dishes[i])) return true;
        }
        return false;
    }

    /**
     * {@link #cultureMatches} 的 GT 侧入口：拿配方自己的 {@code mSpecialItems} 去比，比较用
     * {@code BWUtil::areStacksEqualOrNull}。
     *
     * <p><b>比较必须是"含 NBT"的那一种。</b>培养皿身份 = {@code BioItemList.vanillaBioLabParts} 的物品 + 可选的
     * {@code culture} NBT（{@code BioItemList.java:73-78}），<b>无 NBT 的那一枚就是"空皿"</b>。如果是裸身份比较
     * （{@code item == item}），空皿会对上所有皿，等于把"挑培养皿"整条约束抹掉；{@code GTUtility.areStacksEqual}
     * 除了 item 与 damage，还比 {@code getTagCompound()} 的相等（{@code GTUtility.java:1846-1851}），而
     * {@code BWUtil.areStacksEqualOrNull} 只是给它加了一条"双方为 null 也算相等"（{@code BWUtil.java:200-202}）。
     * GT 自己的配方过滤用的就是这一份（{@code RecipeMapBackend.java:477-478}），所以这里的命中和"配方能被检索到"是同一个
     * 判据，不会出现"检索上了、校验不认"。</p>
     *
     * <p>强制转换照 GT 的写法来：{@code MTEBioVat.java:258} 就是 {@code (ItemStack) recipe.mSpecialItems}。若某个配方把
     * 非 {@code ItemStack} 塞进这个字段，GT 自己那一句会先抛，这里不会比它更早出问题。</p>
     */
    public static boolean recipeCultureMatches(ItemStack[] dishes, ItemStack controllerSlot, Object specialItems) {
        return cultureMatches(dishes, controllerSlot, (ItemStack) specialItems,
            bartworks.util.BWUtil::areStacksEqualOrNull);
    }

    /** The query one candidate culture is asked with; the mixin's recipe lookup is the only implementation. */
    public interface CultureQuery {

        /** The recipes {@code culture} can run on {@code map}, or an empty list - never {@code null} for a well-behaved one. */
        List<GTRecipe> query(RecipeMap<?> map, ItemStack culture);
    }

    /**
     * <b>The dishes are tried from the left, and the first one with any match takes the whole search.</b> Candidates are
     * scanned in the order {@link #cultureCandidates} produced them - dishes 0..3 by slot, duplicates removed keeping the
     * first occurrence, the controller's own slot last - and the scan stops at the first candidate that answers with at
     * least one recipe.
     *
     * <p><b>Why one winner instead of a union.</b> The union used to be returned as a whole, so when two dishes each had a
     * runnable recipe both were in the stream and which one ran was decided by GregTech's own iteration and validation
     * order - a player who put a dish in the first slot could watch the fourth one's recipe run. "From the left" is a rule a
     * player can predict, and it is the rule here: <b>the first candidate with a match answers, and the ones behind it are
     * not even queried</b> (which is also why a match in the second slot costs two lookups and not four).</p>
     *
     * <p><b>Within one candidate nothing is trimmed</b>: if that dish matches three recipes, all three are returned. The
     * priority is between <em>candidates</em>, never inside one.</p>
     *
     * <p>Answers the query's <b>own list</b> rather than a copy - the caller streams it and never mutates it - and answers
     * {@link java.util.Collections#emptyList()} (never {@code null}) when nothing matched, which is the same shape the
     * caller's {@code stream()} needs. A {@code null} candidate array, which a block without dishes produces, gets that
     * empty answer too.</p>
     */
    public static List<GTRecipe> firstMatching(RecipeMap<?> map, ItemStack[] candidates, CultureQuery query) {
        if (candidates == null || query == null) return java.util.Collections.emptyList();
        for (int i = 0, size = candidates.length; i < size; i++) {
            final List<GTRecipe> found = query.query(map, candidates[i]);
            if (found != null && !found.isEmpty()) return found;
        }
        return java.util.Collections.emptyList();
    }

    /** 培养皿候选集：虚拟格在前、控制器槽在后，逐条去重（{@code same} 为 null 安全比较）。 */
    public static ItemStack[] cultureCandidates(ItemStack[] dishes, ItemStack controllerSlot) {
        final ItemStack[] safeDishes = dishes == null ? NO_CULTURES : dishes;
        final ItemStack[] candidates = new ItemStack[safeDishes.length + 1];
        int size = 0;
        for (int i = 0; i < safeDishes.length; i++) {
            final ItemStack dish = safeDishes[i];
            if (dish == null) continue;
            boolean duplicate = false;
            for (int j = 0; j < size; j++) {
                if (bartworks.util.BWUtil.areStacksEqualOrNull(candidates[j], dish)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) candidates[size++] = dish;
        }
        boolean controllerSeen = false;
        for (int j = 0; j < size; j++) {
            if (bartworks.util.BWUtil.areStacksEqualOrNull(candidates[j], controllerSlot)) {
                controllerSeen = true;
                break;
            }
        }
        if (!controllerSeen) candidates[size++] = controllerSlot;
        final ItemStack[] answer = new ItemStack[size];
        System.arraycopy(candidates, 0, answer, 0, size);
        return answer;
    }

    /**
     * 这个模式下物品输入会不会被扣掉。只有天国计划不扣：它的配方物品（NC、催化剂、培养皿）是"在场即算数"的常驻件。
     *
     * <p>扣料点只有一个（见 {@code PeGtBioVatNoConsumeMixin} 的类注释），本方法只是把"该不该扣"这件事变成一个可单测的
     * 布尔，注入侧不自己判。</p>
     */
    public static boolean consumesItems(PeBioVatMode mode) {
        return mode != PeBioVatMode.HEAVEN;
    }

    /**
     * 只扣流体的那个 {@code InputConsumer}，注入侧直接把它赋给 {@code ParallelHelper.inputConsumer}。
     *
     * <p><b>为什么它住在这里而不是住在 mixin 里。</b>{@code PeGtBioVatNoConsumeMixin} 是一个 {@code @Mixin} 类，它在运行期会被
     * 合并进 {@code ParallelHelper}，而类里的<b>方法引用</b>（{@code Xxx::yyy} / lambda）编译成 {@code invokedynamic}，实现方法
     * 的 {@code MethodHandle} 写在 bootstrap 参数里。那是一个常量池条目，不是一条可重定位的调用指令——把这样的引用留在
     * mixin 里，就押在"合并时会把这个句柄的 owner 从 mixin 类改写成语义目标类"这一条上。押错的后果是
     * {@code NoSuchMethodError}，而且只在游戏启动、真正走到 {@code build()} 的那一刻才炸，编译和单测都看不见。
     * 放在一个普通类里，这个句柄由普通的类初始化建立，与 mixin 的合并无关。</p>
     *
     * <p>惰性且只建一次：{@code PeBioVatHost} 的单测不该为了跑算术而去加载 {@code ParallelHelper}，所以这个字段在第一次被
     * 用到之前保持 null。</p>
     */
    public static ParallelHelper.InputConsumer fluidsOnlyConsumer() {
        ParallelHelper.InputConsumer consumer = FluidsOnlyConsumer.INSTANCE;
        if (consumer != null) return consumer;
        consumer = PeBioVatHost::consumeFluidsOnly;
        FluidsOnlyConsumer.INSTANCE = consumer;
        return consumer;
    }

    /** {@link #fluidsOnlyConsumer()} 的持有者：单独一个类，把那次 lazy 初始化挡在 {@code PeBioVatHost} 的类初始化之外。 */
    private static final class FluidsOnlyConsumer {

        private static volatile ParallelHelper.InputConsumer INSTANCE;
    }

    /**
     * 只扣流体：原样交给 {@code GTRecipe.consumeInput}，物品侧传空数组，让它的
     * {@code if (aInputs == null || aInputs.length == 0) return;}（{@code GTRecipe.java:511-513}）接管物品那一半。
     *
     * <p>不复用调用方递进来的 {@code aInputs}：那份数组正是"要不要扣"的答案本身；{@code ParallelHelper} 自己的
     * {@code itemInputs} 字段没被动过，并行数计算读到的仍是机器真实持有的物品。</p>
     */
    private static void consumeFluidsOnly(GTRecipe recipe, int amountMultiplier, FluidStack[] fluidInputs,
        ItemStack[] itemInputs) {
        if (recipe == null) return;
        recipe.consumeInput(amountMultiplier, fluidInputs, GTValues.emptyItemStackArray);
    }
}
