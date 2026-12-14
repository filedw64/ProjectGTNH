package moze_intel.projecte.mixins.ae2;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import bartworks.util.ResultWrongSievert;
import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTRecipeConstants;
import gregtech.api.util.recipe.Sievert;
import moze_intel.projecte.integration.gt.PeBioVatHost;

/**
 * <b>两台培养缸宿主共用的两处注入，都挂在 {@code ProcessingLogic} 上。</b>仓室 61/62 要改的两件事——"放射量判定失败就作废"
 * 与"虚拟培养皿也要能被配方检索到"——在 GTNH 2.8.4 里恰好都在 {@code ProcessingLogic} 这一个基类上有唯一入口，所以本文件
 * 对 {@code MTEBioVat} 与 {@code TST_BiosphereIII} 同时生效，一台一份的只是它们各自的倍率与放射源（见
 * {@code PeGtBioVatMachineMixin} / {@code PeGtBioVatTstMixin}）。
 *
 * <p><b>为什么不是各打一次匿名内部类。</b>两台宿主的 {@code ProcessingLogic} 都是匿名子类
 * （{@code MTEBioVat$1}、{@code TST_BiosphereIII$1}），各自 override 了 {@code validateRecipe}；今天只有这两个类，明天可以是
 * 任意第三方宿主。任务书的判据是"这台机器跑的是不是 {@code BartWorksRecipeMaps.bacterialVatRecipes}"，所以注入要落在
 * <b>调用</b> {@code validateRecipe} 的那一处（基类私有方法 {@code validateAndCalculateRecipe}），而不是某个 override 里——
 * 虚调用在那里被拦下，谁 override 都一样。</p>
 *
 * <p><b>注入一：{@code validateAndCalculateRecipe} 里的 {@code validateRecipe} 调用。</b>
 * {@code ProcessingLogic.java:437}（{@code CheckRecipeResult result = validateRecipe(recipe);}）。这一处是整条链上唯一
 * "接受还是拒绝这张配方"的岔口：{@code validateRecipe} 成功才会往下建 helper 并扣料
 * （{@code :442-452}），失败就地返回、一点东西都不消耗。拦在这里既能改判，也不会有"已经扣过了再改判"的问题。</p>
 *
 * <p>改判只针对两件事，而且都用类型/常量认领，不按类名、也不按配方：</p>
 * <ul>
 * <li><b>放射量</b>——{@link ResultWrongSievert} 这个类型就是"因为放射量被拒"，GT 与两台宿主用的都是它的两个工厂方法
 * （{@code MTEBioVat.java:268,271} 的 {@code insufficientSievert} / {@code wrongSievert}）。</li>
 * <li><b>培养皿</b>——{@link CheckRecipeResultRegistry#NO_RECIPE} 这个常量。天国计划凭虚拟培养皿把配方找了回来
 * （注入二），但机器自己的校验只拿控制器槽去比（{@code MTEBioVat.java:258-259}），虚拟皿不在控制器槽里就会答
 * {@code NO_RECIPE}；这里按"虚拟格 ∪ 控制器槽"重答一次，否则就是"找得到、跑不了"的半个功能。</li>
 * </ul>
 *
 * <p>{@link PeBioVatHost.Snapshot#isHeaven()} 下这两类一律放行；{@link PeBioVatHost.Snapshot#isBiosphere()} 下只有放射量
 * 一条会被重答（虚拟培养皿是天国计划的，生物圈不经过那条分支）。玻璃等级（{@code CheckRecipeResultRegistry:153} 每回调
 * {@code new ResultInsufficientMachineTier(required)}，与 {@code NO_RECIPE} 那个单例不同对象）、输出空间这些拒绝原样保留
 * ——任务书要的是"不再因放射量被拒"，不是"什么都能跑"。</p>
 *
 * <p><b>注入二：{@code findRecipeMatches} 的返回值。</b>培养缸的配方表是
 * {@code .specialSlotSensitive()}（{@code BartWorksRecipeMaps.java:52}），配方检索因此按
 * {@code areStacksEqualOrNull(recipe.mSpecialItems, specialSlot)}（{@code RecipeMapBackend.java:477-478}）过滤：机器喂进
 * 来的 {@code specialSlotItem} 只有一个，而天国计划手上有四个虚拟培养皿，光有 {@code validateRecipe} 的放行是不够的——
 * 配方根本匹配不上，注入一永远不会被问到。所以天国计划这一档改成"每个候选培养皿各查一次、结果并起来"，查询语句与
 * 原生 {@code findRecipeMatches} 逐字一致（{@code ProcessingLogic.java:515-521}），只是 {@code specialSlot} 换了一个。</p>
 *
 * <p><b>没有本模组仓室的机器零改变。</b>两处注入都在第一个语句问 {@link PeBioVatHost#resolve}：它先比
 * {@code getRecipeMap()} 与 {@code bacterialVatRecipes} 的引用，再问结构里有没有本模组仓室。任一不成立就立刻返回——注入一
 * 把原答案原样交回（等于没拦），注入二根本不碰返回值，GT 自己那条流原封不动地流下去。注入二在候选集里没有一个非空虚拟
 * 培养皿时也直接返回，所以"开着天国计划但没挑培养皿"的机器与原生逐字同行为。</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtBioVatValidationMixin {

    /** {@code MTEBioVat.java:124} 的同一个兜底值：配方没写放射量时按"0、不要求精确"算。 */
    private static final Sievert NO_SIEVERT = new Sievert(0, false);

    /** {@code ProcessingLogic.java:38}: 这台逻辑所属的机器，也就是"是不是培养缸宿主"要问的那台。 */
    @Shadow
    protected IVoidable machine;

    /** {@code ProcessingLogic.java:43}: 机器喂进特殊槽的物品；培养缸在 {@code setupProcessingLogic} 里把它设成控制器槽。 */
    @Shadow
    protected ItemStack specialSlotItem;

    /** {@code ProcessingLogic.java:41}: 本次检查的物品输入。 */
    @Shadow
    protected ItemStack[] inputItems;

    /** {@code ProcessingLogic.java:42}: 本次检查的流体输入。 */
    @Shadow
    protected FluidStack[] inputFluids;

    /** {@code ProcessingLogic.java:69}: 上一次命中的配方，原生拿它做 {@code cachedRecipe} 快路径。 */
    @Shadow
    protected GTRecipe lastRecipe;

    /** {@code ProcessingLogic.java:58}: 配方缓存开关，查询语句要照着传。 */
    @Shadow
    protected boolean recipeCaching;

    /**
     * <b>注入一。</b>拦下 {@code validateAndCalculateRecipe} 里对 {@code validateRecipe} 的那次虚调用
     * （{@code ProcessingLogic.java:437}），在放射量这一件事上重答。
     *
     * <p>先照原样调一次：{@code MTEBioVat$1.validateRecipe} 与 {@code TST_BiosphereIII$1.validateRecipe} 都在返回失败之前把
     * 配方的放射量写进机器的 {@code mNeededSievert}（{@code MTEBioVat.java:260}），这个副作用是 {@code onPostTick} 里
     * "输出要不要清掉"那一句的依据（{@code :619}），所以必须让它照常跑完，不能因为我们要改判就跳过它。</p>
     *
     * <p><b>为什么 handler 的第一个参数是 receiver。</b>被拦的是一次 {@code invokevirtual}，操作数栈顶就是 receiver；本工程
     * 已有的同形注入（{@code PeGtBigParallelMixin.pe$bigParallel(ProcessingLogic self, GTRecipe recipe)}）同样把它显式写在
     * 第一个参数上。而"拿回原答案"不能用 {@code @Shadow}：receiver 在这里是个参数、不是 {@code this}，把它强转成 mixin 类会
     * 在运行期抛 {@code ClassCastException}（mixin 类是被合并<em>进</em>目标类的，目标类的实例并不是它的实例）。所以原答案
     * 走 {@link PeGtProcessingLogicAccess#pe$nativeValidateRecipe} 那道 {@code @Invoker}——接口 mixin 会真的被目标类实现，
     * 强转成立，而且 {@code @Invoker} 是虚调用，落到机器自己的 override 上。</p>
     */
    @Redirect(
        method = "validateAndCalculateRecipe(Lgregtech/api/util/GTRecipe;)Lgregtech/api/logic/ProcessingLogic$CalculationResult;",
        at = @At(
            value = "INVOKE",
            target = "Lgregtech/api/logic/ProcessingLogic;validateRecipe(Lgregtech/api/util/GTRecipe;)Lgregtech/api/recipe/check/CheckRecipeResult;"),
        require = 1)
    private CheckRecipeResult pe$screenSievert(ProcessingLogic self, GTRecipe recipe) {
        final CheckRecipeResult original = ((PeGtProcessingLogicAccess) (Object) self)
            .pe$nativeValidateRecipe(recipe);
        final PeBioVatHost.Snapshot snapshot = PeBioVatHost.resolve(this.machine);
        if (snapshot.isNone()) return original;
        if (original != null && original.wasSuccessful()) return original;

        if (snapshot.isHeaven()) {
            // 天国计划：放射量需求整条作废，两种判定（isExact / 最小值）都走到了这里，一起放行。
            if (original instanceof ResultWrongSievert) return CheckRecipeResultRegistry.SUCCESSFUL;
            // 第二条放行理由：培养皿。注入二已经能凭虚拟培养皿把配方找出来，但机器自己的 validateRecipe 只拿
            // 控制器槽去比（MTEBioVat.java:258-259），虚拟皿不在控制器槽里，于是它答 NO_RECIPE —— 配方找得到、
            // 校验不认，是半个功能。这里按"虚拟格 ∪ 控制器槽"重答一次才闭环。
            if (original == CheckRecipeResultRegistry.NO_RECIPE && PeBioVatHost
                .recipeCultureMatches(snapshot.cultures(), this.specialSlotItem, recipe.mSpecialItems)) {
                return CheckRecipeResultRegistry.SUCCESSFUL;
            }
            // 玻璃等级（ResultInsufficientMachineTier，CheckRecipeResultRegistry:153 造的新对象）等其它拒绝原样保留。
            return original;
        }

        if (!(original instanceof ResultWrongSievert)) return original;
        // 生物圈：机器的放射量就是模块给的那个恒定值，用它对同一条需求重答一次。
        final Sievert wanted = recipe.getMetadataOrDefault(GTRecipeConstants.SIEVERT, NO_SIEVERT);
        if (wanted == null) return original;
        final int provided = snapshot.sievert();
        final boolean satisfied = wanted.isExact ? provided == wanted.sievert : provided >= wanted.sievert;
        return satisfied ? CheckRecipeResultRegistry.SUCCESSFUL : original;
    }

    /**
     * <b>注入二。</b>天国计划手上有几个虚拟培养皿，就把配方检索跑几次，结果并起来交给 GT。
     *
     * <p>并集而不是"第一次命中"：四个虚拟培养皿是玩家同时供着的四种菌，同一批输入可能同时满足其中两个配方，原生
     * {@code findAll} 本来就是把所有命中交给上层的循环（{@code ProcessingLogic.java:415-425} 逐个校验、取第一个成功的），
     * 这里保持同样的语义。</p>
     */
    @Inject(
        method = "findRecipeMatches(Lgregtech/api/recipe/RecipeMap;)Ljava/util/stream/Stream;",
        at = @At("RETURN"),
        cancellable = true,
        require = 1)
    private void pe$findWithVirtualCultures(RecipeMap<?> map, CallbackInfoReturnable<Stream<GTRecipe>> cir) {
        if (map == null) return;
        final PeBioVatHost.Snapshot snapshot = PeBioVatHost.resolve(this.machine);
        if (!snapshot.isHeaven()) return;
        if (!pe$hasVirtualCulture(snapshot.cultures())) return;
        // <b>No null guard on the inputs.</b> The native query hands whatever it has to the builder, and the builder takes
        // {@code null} for either side ({@code FindRecipeQuery.items/fluids} are {@code @Nullable}). The dual-input path
        // proves it matters: {@code tryCachePossibleRecipesFromPattern} sets the inputs from the pattern
        // ({@code ProcessingLogic:147-149}), and a pattern that declares no fluids - or a reset input set - is null, not
        // empty. An earlier version of this hook returned early in exactly that state, which is the pattern path losing its
        // virtual dishes.
        final ItemStack[] candidates = PeBioVatHost.cultureCandidates(snapshot.cultures(), this.specialSlotItem);
        // <b>From the left: the first dish with any match takes the whole search.</b> Returning the union of every dish let
        // GregTech's own order decide which recipe ran, so a dish in the first slot could run the fourth one's recipe. The
        // rule (and the reason the later candidates are not even queried) lives in PeBioVatHost#firstMatching, where it can
        // be tested; this line only hands it the real lookup.
        cir.setReturnValue(
            PeBioVatHost.firstMatching(map, candidates, this::pe$query)
                .stream());
    }

    /** 天国计划真的挑过培养皿才值得改写检索；一个都没有时原生那条流已经是完整答案。 */
    private static boolean pe$hasVirtualCulture(ItemStack[] cultures) {
        if (cultures == null) return false;
        for (int i = 0; i < cultures.length; i++) {
            if (cultures[i] != null) return true;
        }
        return false;
    }

    /**
     * 原生 {@code findRecipeMatches} 的查询语句（{@code ProcessingLogic.java:515-521}）逐字复制，只换 {@code specialSlot}。
     * 复制而不是复用一个"临时改字段再调自己"的写法：后者要么递归回这条注入，要么在又一次配方检查前留下被改过的
     * {@code specialSlotItem}，两种都比五行重复贵。
     */
    private List<GTRecipe> pe$query(RecipeMap<?> map, ItemStack specialSlot) {
        final List<GTRecipe> found = new ArrayList<>();
        map.findRecipeQuery()
            .caching(this.recipeCaching)
            .items(this.inputItems)
            .fluids(this.inputFluids)
            .specialSlot(specialSlot)
            .cachedRecipe(this.lastRecipe)
            .findAll()
            .forEach(found::add);
        return found;
    }
}
