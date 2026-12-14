package moze_intel.projecte.mixins.ae2;

import java.util.Set;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import gregtech.api.interfaces.tileentity.IVoidable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.util.GTRecipe;
import gregtech.common.tileentities.machines.IDualInputInventoryWithPattern;
import moze_intel.projecte.integration.gt.HatchRole;
import moze_intel.projecte.integration.gt.PePetrochemical;

/**
 * 角色 33/34/35 的接管注入点：<b>蒸馏塔主机一旦开着石化模块，它的配方检索只看得见那个模块那张表</b>。
 *
 * <p><b>为什么挂 {@code findRecipeMatches} 而不是换掉 {@code getRecipeMap()}。</b>
 * {@code ProcessingLogic.process()}（{@code ProcessingLogic.java:412}）是唯一取配方的入口，它把
 * {@code recipeMap} 交给 {@code findRecipeMatches(RecipeMap)}（:511-522），后者再用
 * {@code map.findRecipeQuery()...findAll()} 产出候选。在这一个方法的 HEAD 上把 map 换掉，等于让 GT 自己用我们的表
 * 再查一次——匹配、缓存、去重、并行计算、产物结算全部还是 GT 的代码，本模组只回答"查哪张表"。反过来把
 * {@code getRecipeMap()} 改掉会让 NEI、拓扑、配方锁定与别的角色看到一张不存在的表。</p>
 *
 * <p><b>为什么是 {@code require = 1}。</b>目标方法消失（GT 换实现）时加载期就报错，而不是安静地退回"三个角色都不
 * 生效"。这是本模组所有注入点的约定。</p>
 *
 * <p><b>递归与忙标志。</b>接管的方式是"再调一次自己"（{@code findRecipeMatches(自己的表)}），那一次会重新进入本方法。
 * 三层护住：{@link #pe$busy}（外层的调用在窗口内不再接管）、{@code own == map}（内层的 map 已经是自己那张表，直接
 * 放行）、以及 {@code mapOf(mode) == null}（表还没建出来时什么都不做）。忙标志只在外层那一次调用返回后落下——与
 * {@code PeGtSecondSelfUnionMixin} 同一条理由：内层流是惰性的，但接管发生在<b>调用</b>上，所以窗口只需要覆盖那次调用。</p>
 *
 * <p><b>样板缓存窗口。</b>{@code AEMixinPlugin.pe$secondSelfCacheBuild(this)} 为真时本方法不接管：
 * {@code tryCachePossibleRecipesFromPattern}（{@code ProcessingLogic.java:145-170}）用一台机器的输入匹配一次并把
 * 结果按样板槽缓存下来，之后按<b>样板自己的</b>输入回放——在那里换表会让缓存里躺着一批没有人真正持有的配方。角色 29
 * 的注入点用的是同一个窗口，两个 mixin 因此不会互相踩。</p>
 *
 * <p><b>切换模块要清缓存。</b>{@link #pe$refreshMode} 在 {@code process()} 的每次进入比一次仲裁结果，变了就把
 * {@code lastRecipe}、{@code activeDualInv} 与样板缓存一起清掉——GT 自己只在 {@code recipeMapSupplier} 换表的
 * 时候清（:359-365），而我们换的是"表后面那张真表"，它看不见。不清的话切档之后 {@code findAll()} 会带着
 * {@code cachedRecipe(lastRecipe)} 继续把旧表的行认成候选。</p>
 *
 * <p><b>配方锁定：两道闸（见 {@link #pe$writeUnlocked} 与 {@link #pe$ignoreLock}）。</b>锁定分支
 * {@code process()} :399-410 直接吃 {@code SingleRecipeCheck.getRecipe()}，<b>不经过</b> {@code findRecipeMatches}，
 * 所以只接管匹配的话，一条被锁住的配方就绕开了本模块那张表。第一道闸在<b>写入口径</b>上：
 * {@link #pe$writeUnlocked} 把 {@code ProcessingLogic#setRecipeLocking} 的入参在模块生效时改成 {@code false}——字段
 * 因此真的是 {@code false}，{@code process()} 与 {@code createParallelHelper}（:542）两处读者看到的是同一个答案。
 * 第二道闸是 {@link #pe$ignoreLock}：{@code process()} 里那一次 {@code isRecipeLocked} 的读取仍然被 {@code @Redirect}
 * 住，于是"字段在模块开之前就是 true"这种残留也进不了锁定分支。<b>玩家的字段一个字节都不写</b>（既没有一次性的
 * 擦除，也没有备份/恢复表）：模块关掉、换成另一个模块、或者把仓室拆掉之后，GT 下一次
 * {@code setupProcessingLogic} 传进来的就是机器自己那个值，锁定原样可用。</p>
 *
 * <p><b>为什么不能靠"GUI 上不显示"来判断这件事。</b>四个蒸馏塔宿主都没有覆写
 * {@code supportsSingleRecipeLocking()}（{@code MTEMultiBlockBase.java:2884} 恒 {@code false}），而 GT 打开锁定的三条
 * 路径——GUI 点击（{@code IControllerWithOptionalFeatures.java:388-389}）、螺丝刀（{@code MTEMultiBlockBase.java:263-271}）、
 * 存档读回（:383-385）——都以它为门，所以这些宿主上「已锁」本来是打不开的；GUI 上一直按下、带禁止角标的挂锁是 GT 对
 * "本机不支持单配方锁定"的固定画法（{@code MTEMultiBlockBaseGui.java:549-561}），模块开或关都一样。真正的锁定图标读的
 * 是机器自己的字段（{@code MTEMultiBlockBase.java:2889-2891}），而那道闸无论如何都必须留在 {@code ProcessingLogic}
 * 这一侧：玩家的开关、GUI 的状态栏与未来任何一条新的锁定入口都从 {@code isRecipeLocked} 分叉。</p>
 *
 * <p><b>其余绕过路径。</b>样板回放（:387-397）不经过本方法，但 AE 样板推入的缓存被上面的窗口挡掉；
 * {@code MTEMultiBlockBase} 在本版本里没有 {@code mLastRecipe} 字段（{@code grep} 0 命中），配方复用的状态全在
 * {@code ProcessingLogic} 的 {@code lastRecipe} 上，换模块时由 {@link #pe$refreshMode} 清。</p>
 */
@Mixin(value = ProcessingLogic.class, remap = false)
public abstract class PeGtPetrochemicalTakeoverMixin {

    /** {@code ProcessingLogic.java:38}，本逻辑现在服务的机器。 */
    @Shadow protected IVoidable machine;

    /** {@code ProcessingLogic.java:69}，GT 自己的配方复用；换表时必须清（见类注释的最后一段）。 */
    @Shadow protected GTRecipe lastRecipe;

    /** 上一次的样板回放目标；换表时一并清掉。 */
    @Shadow protected IDualInputInventoryWithPattern activeDualInv;

    /** 样板的配方缓存；换表时一并清掉。 */
    @Shadow protected java.util.Map<IDualInputInventoryWithPattern, Set<GTRecipe>> dualInvWithPatternToRecipeCache;

    /** {@code ProcessingLogic.java:40}，只在这里被读一次：{@code process()} 的 {@code :399} 那个锁定分支。 */
    @Shadow protected boolean isRecipeLocked;

    /** GT 自己的匹配，声明而不是重写——复制一份实现会丢掉子类覆盖。 */
    @Shadow protected abstract Stream<GTRecipe> findRecipeMatches(@Nullable RecipeMap<?> map);

    /** 本方法正在替外层那次调用查自己的表时置位，重新进入的接管什么都不做。 */
    @Unique private boolean pe$busy;

    /** 上一次仲裁出来的模块，{@code null} 表示"这台机器没有石化模块"。 */
    @Unique private HatchRole pe$mode;

    /** {@link #pe$mode} 是否已经采过样：{@code null} 是真实答案，不能当"没采过"。 */
    @Unique private boolean pe$modeKnown;

    /**
     * 每次配方检查前比对一次仲裁结果；变了就清 GT 的配方复用与样板缓存。
     *
     * <p>第一次进入只采样不清——一个新逻辑的 {@code lastRecipe} 本来就是空的，清它只是噪声。之后的变化两个方向都算：
     * 无模块 → 有模块（旧的原生蒸馏配方不能继续复用）、有模块 → 另一个模块（三张表互斥）、有模块 → 无（要退回原生）。</p>
     */
    @Inject(method = "process()Lgregtech/api/recipe/check/CheckRecipeResult;", at = @At("HEAD"), require = 1)
    private void pe$refreshMode(CallbackInfoReturnable<CheckRecipeResult> cir) {
        if (!(machine instanceof MTEMultiBlockBase)) return;
        final HatchRole now = PePetrochemical.mode(machine);
        if (pe$modeKnown && now == pe$mode) return;
        final boolean first = !pe$modeKnown;
        pe$modeKnown = true;
        pe$mode = now;
        if (first) return;
        lastRecipe = null;
        activeDualInv = null;
        if (dualInvWithPatternToRecipeCache != null) dualInvWithPatternToRecipeCache.clear();
    }

    /**
     * <b>模块生效时让 {@code process()} 的配方锁定分支整段跳过</b>，从而落到普通匹配（也就是本模块那张表）。
     *
     * <p><b>为什么必须堵。</b>{@code process()} 的锁定分支（{@code ProcessingLogic.java:399-410}）在
     * {@code isRecipeLocked && recipeLockableMachine.getSingleRecipeCheck() != null} 时直接
     * {@code validateAndCalculateRecipe(singleRecipeCheck.getRecipe())}，<b>一次都不调用</b> {@link #pe$takeover}。
     * 于是"这台机器的蒸馏塔表被整体替换"在一条被锁住的原生配方面前是假的：玩家锁住一条原生蒸馏塔配方，它照样跑。</p>
     *
     * <p><b>它现在是第二道闸。</b>第一道是 {@link #pe$writeUnlocked}：模块生效时 GT 自己的写入口径就把
     * {@code isRecipeLocked} 写成 {@code false}，所以本方法读到的是 {@code false} 而不是"被瞒住的 {@code true}"。
     * 留在这里的理由是那<b>一次</b>不经过写入口的模型——模块开之前字段就已经是 {@code true}、之后没有任何一次
     * {@code setupProcessingLogic} 跑过（或者未来某条绕开它的调用路径）。@Redirect 只改这一次读取的<b>返回值</b>，
     * 字段原值不动：玩家的开关、GUI 上的显示以及关掉模块之后的行为都原样恢复，异常路径上没有脏状态可留。</p>
     *
     * <p>两个注入点合起来的结论是"模块生效时既跑不了锁定配方、也不存在先被写进去的锁定状态"；玩家的字段一次都没有
     * 被写过（见 {@link #pe$writeUnlocked} 的第三段），所以恢复路径就是"什么都不用做"。</p>
     *
     * <p><b>读的是 {@link #pe$refreshMode} 刚采过的那个答案</b>（{@code process()} 的 HEAD 一定先跑完），所以这次判断
     * 不重复调用 {@link PePetrochemical#mode}：没有模块的机器只多一次字段读加一次 {@code null} 比较。
     * {@code pe$mode} 为空时原样回答 {@code isRecipeLocked}，锁定分支与今天逐字相同。</p>
     */
    @Redirect(method = "process()Lgregtech/api/recipe/check/CheckRecipeResult;", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
        target = "Lgregtech/api/logic/ProcessingLogic;isRecipeLocked:Z"), require = 1)
    private boolean pe$ignoreLock(ProcessingLogic self) {
        return pe$mode == null && isRecipeLocked;
    }

    /**
     * <b>模块生效时 GT 自己的写入口径就写"未锁"</b>：只拦 {@code setRecipeLocking} 那一次<b>入参</b>。
     *
     * <p><b>这是 {@code isRecipeLocked} 唯一的写入口。</b>{@code ProcessingLogic.java:101-105} 把
     * {@code recipeLockableMachine} 与 {@code isRecipeLocked} 一起写下去（:40 是声明，:399 与 :542 是仅有的两个读者），
     * 而 {@code MTEMultiBlockBase.setupProcessingLogic}（:1006-1014）在<b>每一次</b>配方检查前都调它一次
     * （{@code checkProcessing()} :976 → :1012，参数就是机器自己的 {@code isRecipeLockingEnabled()}）。所以在模块生效
     * 期间，GT 每隔一次检查就把"未锁"重新写一遍：{@code process()} 的锁定分支整段跳过、{@code createParallelHelper}
     * 那一侧也不再用 {@code SingleRecipeCheck} 掐并行，两台读者拿到的是同一个答案。</p>
     *
     * <p><b>为什么改入参而不是写字段。</b>玩家的开关存在机器上（{@code MTEMultiBlockBase.mLockedToSingleRecipe}），
     * 这里的 {@code boolean} 只是它的一个副本；把副本改成 {@code false} 不需要任何备份/恢复表，也不会在区块卸载、
     * 存档保存或异常路径上留下"玩家想锁却锁不上"的残留：模块关掉（或换成另一个模块、或拆掉仓室）之后，
     * 下一次 {@code setupProcessingLogic} 传进来的就是机器自己的值，锁定原样可用。</p>
     *
     * <p><b>成本。</b>GT 报 {@code false} 的时候（也就是这台机器本来就没锁）函数在第一次比较后返回，连仲裁都不问；
     * 只有"玩家确实锁着东西"的机器才走一次 {@link PePetrochemical#mode}，而它对非蒸馏塔主机早退在一次配方表身份
     * 比较上。没有模块的机器因此一秒也走不到输出总线扫描。</p>
     *
     * <p><b>与 {@link #pe$ignoreLock} 的关系。</b>这条是根治（字段真的是 {@code false}，所有读者一致），{@code @Redirect}
     * 那条留作第二道闸：模块开之前就已经是 {@code true} 的模型（或未来任何一条不经过 {@code setupProcessingLogic} 的
     * 调用路径）仍然进不了锁定分支。两条都只读、都只作用于模块生效的机器。</p>
     */
    @ModifyVariable(method = "setRecipeLocking(Lgregtech/api/interfaces/tileentity/IRecipeLockable;Z)Lgregtech/api/logic/ProcessingLogic;",
        at = @At("HEAD"), argsOnly = true, require = 1)
    private boolean pe$writeUnlocked(boolean locked) {
        if (!locked) return false;
        return PePetrochemical.mode(machine) == null;
    }

    /**
     * 接管：这台机器要是蒸馏塔主机且开着石化模块，就只返回那个模块那张表的匹配结果。
     *
     * <p>没有模块的机器在这里付的是 {@link PePetrochemical#mode} 的早退（一次类型判断加一次配方表身份比较），
     * 非蒸馏塔主机一秒也走不到输出总线扫描；本模组没装在服务器上时 {@code mode} 恒为 {@code null}，整个功能一行都不执行。</p>
     */
    @Inject(method = "findRecipeMatches(Lgregtech/api/recipe/RecipeMap;)Ljava/util/stream/Stream;", at = @At("HEAD"),
        cancellable = true, require = 1)
    private void pe$takeover(@Nullable RecipeMap<?> map, CallbackInfoReturnable<Stream<GTRecipe>> cir) {
        if (pe$busy) return;
        if (!(machine instanceof MTEMultiBlockBase)) return;
        final HatchRole mode = PePetrochemical.mode(machine);
        if (mode == null) return;
        final RecipeMap<?> own = PePetrochemical.mapOf(mode);
        if (own == null || own == map) return;
        // 样板缓存的一次性匹配不许被换表：缓存下来的行之后会按样板自己的输入回放。
        if (AEMixinPlugin.pe$secondSelfCacheBuild(this)) return;
        pe$busy = true;
        try {
            cir.setReturnValue(findRecipeMatches(own));
        } finally {
            pe$busy = false;
        }
    }
}
