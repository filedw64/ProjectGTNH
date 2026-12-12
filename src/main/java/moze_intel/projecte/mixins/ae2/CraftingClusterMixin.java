package moze_intel.projecte.mixins.ae2;

import moze_intel.projecte.integration.ae2.CarryN;
import moze_intel.projecte.integration.ae2.NcSlotLease;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.crafting.ICraftingJob;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingMedium;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.security.MachineSource;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.WorldCoord;
import appeng.crafting.MECraftingInventory;
import appeng.me.cache.CraftingGridCache;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.tile.crafting.TileCraftingTile;
import appeng.util.Platform;
import moze_intel.projecte.integration.ae2.AEBlock;
import moze_intel.projecte.integration.ae2.AETier;
import moze_intel.projecte.integration.ae2.SplitCPU;
import moze_intel.projecte.integration.ae2.TileParallelAssembler;
import moze_intel.projecte.integration.ae2.TileSplitter;
import moze_intel.projecte.utils.PELogger;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CraftingCPUCluster.class, remap = false)
public abstract class CraftingClusterMixin implements SplitCPU {
    @Shadow private boolean isDestroyed;
    @Shadow private long availableStorage;
    @Shadow private int accelerator;
    @Shadow private MachineSource machineSrc;
    @Shadow @org.spongepowered.asm.mixin.Final private LinkedList<TileCraftingTile> tiles;
    @Shadow public abstract boolean isBusy();
    @Shadow public abstract long getUsedStorage();
    @Shadow @org.spongepowered.asm.mixin.Final private int[] usedOps;
    @Shadow @org.spongepowered.asm.mixin.Final private Map<ICraftingPatternDetails, ?> tasks;
    /**
     * 天璇装配线在场时，这台合成 CPU 每个 tick 的配方执行预算是量出来的，不是写死的：本 tick 花了多久、做了几次
     * 配方操作（见 pe$measure），下一个 tick 就按"贴着 PE_INSTANT_TICK_TARGET_NS 跑"来给额度。原版额度写在 695
     * me/cluster/implementations/CraftingCPUCluster.java:706，就是 accelerator + 1，由并行处理单元决定：插满八个
     * 单元的 CPU 也只有十几个配方/tick，而即时档装配线一次推送就完成一条配方（见 TileParallelAssembler.offer），
     * 于是并行数成了整条线的瓶颈。
     *
     * <p>这一组常量是全部旋钮，集中在一处，方便日后调整：调大 PE_INSTANT_TICK_TARGET_NS 会成比例抬高预算与单 tick
     * 耗时（极端值会造成明显卡顿甚至看门狗超时，因为 706 行拿到的是一个 tick 的额度，而它可以在这一个 tick 内全部
     * 花光），调小更保守；MIN 是"再慢也要有推进"的下限，MAX 是 EMA 被一次 GC 或区块加载带偏时的硬上限。
     */
    // Mixin requires every static field in a mixin to be private: a merged non-private static would land on the
    // target class and could collide with its own members (the mixer rejects the whole class otherwise).
    private static final long PE_INSTANT_TICK_TARGET_NS = 4_000_000L;
    private static final int PE_INSTANT_BUDGET_MIN = 64;
    private static final int PE_INSTANT_BUDGET_MAX = 65536;
    private static final int PE_INSTANT_BUDGET_SEED = 4096;
    /** 两次"本 CPU 的任务里有没有天璇装配线"扫描之间的间隔（tick）。一次扫描是每个任务一次 HashMap 查表
     *  （695 me/cache/CraftingGridCache.java:605-613），不读世界；所以装配线被拆掉、或者任务全都换回普通接口供货
     *  之后，最多这么久就回到原版预算。 */
    private static final int PE_INSTANT_RECHECK_TICKS = 20;
    @Unique private CraftingGridCache pe$cache;
    @Unique private boolean pe$instantMedium;
    @Unique private int pe$instantRecheck;
    /** 本次调用有没有真的走到 706 行（redirect 打钩、RETURN 消费后清掉）：695 CraftingCPUCluster.java:693、:697、
     *  :703 三条早退路径不经过 706，也就没有本次操作的计数可言。 */
    @Unique private boolean pe$reached;
    /** 本次调用时 mediums 里有天璇装配线吗（redirect 写入）。RETURN 只在这台 CPU 真的在喂装配线时才测量。 */
    @Unique private boolean pe$instant;
    @Unique private long pe$tickStartNs;
    /** 一次配方操作要多少纳秒的滚动平均；0 表示还没测出来，此时用 SEED。 */
    @Unique private double pe$nsPerOp;
    /** 下一个 tick 的预算，也是安全阀对半砍的对象。 */
    @Unique private int pe$budget = PE_INSTANT_BUDGET_SEED;
    /** 安全阀：上一次耗时超过三倍目标，预算已被直接减半；本 tick 沿用减半后的值，直到有一个 tick 回到目标线内。 */
    @Unique private boolean pe$valve;
    @Unique private int pe$maxOperations;
    @Unique private CraftingCPUCluster pe$root;
    @Unique private int pe$lane;
    @Unique private List<CraftingCPUCluster> pe$lanes = new ArrayList<>();
    @Unique private long pe$total;

    public List<CraftingCPUCluster> pe$getLanes() { return pe$lanes; }
    public void pe$configure(CraftingCPUCluster root, int lane, MachineSource source,
            java.util.Collection<TileCraftingTile> members, int operations) {
        pe$root = root; pe$lane = lane; machineSrc = source; tiles.addAll(members); accelerator = operations;
    }

    @Inject(method = "done()V", at = @At("HEAD"))
    private void pe$create(CallbackInfo ci) {
        if (pe$root != null || !pe$lanes.isEmpty()) return;
        AETier best = null;
        for (TileCraftingTile tile : tiles) {
            if (tile instanceof TileSplitter && (best == null || AEBlock.tier(tile).ordinal() > best.ordinal()))
                best = AEBlock.tier(tile);
        }
        if (best == null) return;
        long base = availableStorage;
        long extra = best == AETier.DARK ? base / 2 : base;
        int additions = best == AETier.DARK ? 1 : best == AETier.RED ? 2 : 4;
        for (int i = 0; i < additions; i++)
            availableStorage = Long.MAX_VALUE - availableStorage < extra ? Long.MAX_VALUE : availableStorage + extra;
        accelerator = (int) Math.min(Integer.MAX_VALUE - 1D, Math.ceil((accelerator + 1D) * best.multiplier) - 1D);
        pe$total = availableStorage;
        pe$maxOperations = accelerator + 1;
        CraftingCPUCluster self = (CraftingCPUCluster) (Object) this;
        for (int i = 1; i < best.splits; i++) {
            CraftingCPUCluster lane = new CraftingCPUCluster(new WorldCoord(0, 0, 0), new WorldCoord(0, 0, 0));
            ((SplitCPU) (Object) lane).pe$configure(self, i, machineSrc, tiles, accelerator);
            pe$lanes.add(lane);
        }
    }

    public long pe$recentOperations() { return (long) usedOps[0] + usedOps[1] + usedOps[2]; }
    public int pe$operationLimit(CraftingCPUCluster caller) {
        long used = caller == (Object) this ? 0 : pe$recentOperations();
        for (CraftingCPUCluster lane : pe$lanes) if (lane != caller) used += ((SplitCPU) (Object) lane).pe$recentOperations();
        return (int) Math.max(0, pe$maxOperations - used);
    }
    @Inject(method = "updateCraftingLogic(Lappeng/api/networking/IGrid;Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At("HEAD"))
    private void pe$shareOperations(IGrid grid, appeng.api.networking.energy.IEnergyGrid energy,
            CraftingGridCache cache, CallbackInfo ci) {
        pe$tickStartNs = System.nanoTime();
        pe$cache = cache;
        if (pe$root != null) accelerator = ((SplitCPU) (Object) pe$root).pe$operationLimit((CraftingCPUCluster) (Object) this) - 1;
        else if (!pe$lanes.isEmpty()) accelerator = pe$operationLimit((CraftingCPUCluster) (Object) this) - 1;
    }

    /**
     * 706 行读 accelerator 的那一次读取。返回 Math.max(accelerator, budget - 1)，706 行再补上 +1、减掉 usedOps 的
     * 三 tick 之和，于是"有装配线时额度至少 budget"；budget 是本 tick 的实测预算（见 pe$budgetForThisTick）。没有
     * 装配线时原样返回 accelerator，与原版逐字节等价。
     *
     * <p>handler 必须把宿主实例作为第一个入参（Mixin 0.8 的 GETFIELD @Redirect 签名是 (LTarget;)I；无参形式会被
     * 判为 invalid signature，这一点由运行时 InvalidInjectionException 证实："Not enough arguments: expected
     * argument type CraftingCPUCluster at index 0"），返回类型必须是字段类型 int。注入点在本方法内唯一——695
     * CraftingCPUCluster.java:706 是唯一的读取，:344 是累加、:1223 在 getCoProcessors 里，都不属于本方法。
     *
     * <p>顺手给测量打两个钩：pe$reached 说明本次调用确实走到了 706，pe$instant 说明这台 CPU 此刻在喂装配线。
     * RETURN 只有看到这两个都为真才更新 EMA，于是早退路径（:693/:697/:703）和没有装配线的 CPU 都不会污染测量。
     *
     * <p>为什么用 max 而不是直接替换：accelerator 同时承载着我们自己的拆分 CPU 配额（pe$shareOperations 在本方法
     * 开头把它设成"每股配额 - 1"，而 695 CraftingCPUCluster.java:344 则按并行处理单元累加）。装配线在场时这条配额
     * 会被预算顶掉，也就是拆分 CPU 的每股限流让位于装配线吞吐——有意的取舍，代价见报告。
     *
     * <p>只改这一次读取、不动字段本身：:1223 getCoProcessors 报的并行处理单元数、以及状态界面上显示的数字都原样
     * 不变。
     */
    @Redirect(method = "updateCraftingLogic(Lappeng/api/networking/IGrid;Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lappeng/me/cluster/implementations/CraftingCPUCluster;accelerator:I"))
    private int pe$budgetForAssembler(CraftingCPUCluster self) {
        pe$reached = true;
        pe$instant = pe$instantMediumPresent();
        if (!pe$instant) return accelerator;
        return Math.max(accelerator, pe$budgetForThisTick() - 1);
    }

    /** 本 tick 给多少额度：安全阀生效时沿用被砍过的值，否则按"目标耗时 / 单次操作耗时"反推，夹在 MIN 与 MAX 之间；
     *  EMA 还没测出来时用 SEED。 */
    @Unique private int pe$budgetForThisTick() {
        if (pe$valve) return pe$budget;
        int next = pe$nsPerOp > 0
                ? (int) Math.min((double) PE_INSTANT_BUDGET_MAX,
                        Math.max((double) PE_INSTANT_BUDGET_MIN, PE_INSTANT_TICK_TARGET_NS / pe$nsPerOp))
                : PE_INSTANT_BUDGET_SEED;
        pe$budget = next;
        return next;
    }

    /**
     * 量本 tick 的真实代价，据此收敛预算。opsDone 取 usedOps[0]：695 CraftingCPUCluster.java:721 写回的正是
     * started - remainingOperations，也就是"本 tick 执行了几个配方操作"（:707 的 started 是方法内局部变量，
     * @Shadow 拿不到；usedOps[0] 就是那个差的落点）。读它之前必须先看 pe$reached：早退的三条路径不经过 :719-721
     * 的移位，usedOps[0] 还是上一 tick 的旧数，拿旧数当本 tick 的分母会把预算越算越大。
     *
     * <p>EMA：nsPerOp = nsPerOp * 0.8 + (elapsed / ops) * 0.2。等价于"下个预算 ≈ 上个预算 × 目标 / 实测"，所以不动点
     * 是实测耗时贴在 PE_INSTANT_TICK_TARGET_NS 上，与"一次操作到底几纳秒"的绝对值无关；本 tick 的固定开销
     * （canCraft、isBusy、记账）也落在分母里被一起摊销，只会让第一次收敛偏保守，随后自行放大回来。
     *
     * <p>安全阀：一次畸形开销（GC、区块加载、别的模组抢时间）会把 elapsed 顶到三倍目标以上，这时不等 EMA 慢慢收敛，
     * 直接把下一个 tick 的预算对半砍（不低于 MIN），连续超就连续砍到 MIN，回到目标线内才解除。于是同一段畸形开销
     * 不可能以同样大小再来一次，单 tick 耗时也不会被一次抖动带到失控。
     */
    @Inject(method = "updateCraftingLogic(Lappeng/api/networking/IGrid;Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At("RETURN"))
    private void pe$measure(IGrid grid, appeng.api.networking.energy.IEnergyGrid energy, CraftingGridCache cache,
            CallbackInfo ci) {
        boolean reached = pe$reached;
        pe$reached = false;
        if (!reached || !pe$instant) return;
        long elapsedNs = System.nanoTime() - pe$tickStartNs;
        int opsDone = usedOps[0];
        if (opsDone <= 0) return;
        double perOp = (double) elapsedNs / opsDone;
        pe$nsPerOp = pe$nsPerOp > 0 ? pe$nsPerOp * 0.8 + perOp * 0.2 : perOp;
        if (elapsedNs > PE_INSTANT_TICK_TARGET_NS * 3) {
            pe$valve = true;
            pe$budget = Math.max(PE_INSTANT_BUDGET_MIN, pe$budget / 2);
        } else if (elapsedNs <= PE_INSTANT_TICK_TARGET_NS) {
            pe$valve = false;
        }
    }

    /** 限频后的判定：每 PE_INSTANT_RECHECK_TICKS 个 tick 真扫一次，其余时候读缓存。计数从 0 起，所以一台 CPU 开工
     *  的第一个 tick 就会扫；那时网格的配方表要是还没建好（装配线刚放下、图案变化事件还没派发完），这一小段窗口
     *  里退回原版预算，最多 20 tick 后自行恢复。 */
    @Unique private boolean pe$instantMediumPresent() {
        if (pe$instantRecheck > 0) {
            pe$instantRecheck--;
            return pe$instantMedium;
        }
        pe$instantRecheck = PE_INSTANT_RECHECK_TICKS;
        pe$instantMedium = pe$scanMediums();
        return pe$instantMedium;
    }

    /** 本 CPU 的任务里，有没有哪一条的 mediums 里坐着即时档的天璇装配线。mediums 走 695
     *  me/cache/CraftingGridCache.java:605 getMediums：任务键本身就是配方键，取回来的还是共享列表本体（缺项时是
     *  ImmutableList.of()），所以这里不分配、不读世界，只有 instanceof 命中时才读一次方块（isAssemblyLine 要
     *  AEBlock.tier）。
     *
     *  <p>不用 parallelismProvider：它只在一种配方有多个 medium 时才被写入（695 CraftingCPUCluster.java:776-778 判
     *  mediumsList.size() > 1 才给 mediumListCheck 赋值，:929/:955 才 put），"只有装配线提供这种配方"——最常见的
     *  用法、也正是必须抬预算的那一种——永远不在里面，照它判会在单 medium 的配方上一直判否。
     *
     *  <p>instanceof 之外再问 isAssemblyLine()：metered 档现在根本进不了 mediums（本项目 TileParallelAssembler.java
     *  :218 只有即时档会 provideCrafting），但那道门是别人随时会改的，多一次读换一层保险，代价是每 20 tick 最多一次
     *  方块读。 */
    @Unique private boolean pe$scanMediums() {
        CraftingGridCache cache = pe$cache;
        if (cache == null) return false;
        for (ICraftingPatternDetails details : tasks.keySet()) {
            for (ICraftingMedium medium : cache.getMediums(details)) {
                if (medium instanceof TileParallelAssembler
                        && ((TileParallelAssembler) medium).isAssemblyLine()) return true;
            }
        }
        return false;
    }

    public long pe$free() {
        long used = isBusy() ? Math.min(pe$total, Math.max(0, getUsedStorage())) : 0;
        for (CraftingCPUCluster lane : pe$lanes) {
            if (lane.isBusy()) used = Math.min(pe$total, used + Math.min(pe$total - used, lane.getUsedStorage()));
        }
        return Math.max(0, pe$total - used);
    }

    @Inject(method = "getAvailableStorage()J", at = @At("HEAD"), cancellable = true)
    private void pe$capacity(CallbackInfoReturnable<Long> cir) {
        if (pe$root != null) {
            cir.setReturnValue(isBusy() ? getUsedStorage() : ((SplitCPU) (Object) pe$root).pe$free());
        } else if (!pe$lanes.isEmpty()) cir.setReturnValue(isBusy() ? getUsedStorage() : pe$free());
    }

    @Inject(method = "submitJob(Lappeng/api/networking/IGrid;Lappeng/api/networking/crafting/ICraftingJob;Lappeng/api/networking/security/BaseActionSource;Lappeng/api/networking/crafting/ICraftingRequester;)Lappeng/api/networking/crafting/ICraftingLink;", at = @At("HEAD"), cancellable = true)
    private void pe$allocate(IGrid grid, ICraftingJob job, BaseActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingLink> cir) {
        if (pe$root != null || !pe$lanes.isEmpty()) {
            long free = pe$root != null ? ((SplitCPU) (Object) pe$root).pe$free() : pe$free();
            if (job.getByteTotal() < 0 || job.getByteTotal() > free) {
                cir.setReturnValue(null);
                return;
            }
            long own = isBusy() ? Math.max(0, getUsedStorage()) : 0;
            availableStorage = Long.MAX_VALUE - free < own ? Long.MAX_VALUE : free + own;
        }
    }

    @Inject(method = "getCoProcessors()I", at = @At("HEAD"), cancellable = true)
    private void pe$displayParallel(CallbackInfoReturnable<Integer> cir) {
        if (pe$root != null) cir.setReturnValue(pe$root.getCoProcessors());
        else if (!pe$lanes.isEmpty()) cir.setReturnValue(pe$maxOperations - 1);
    }

    @Inject(method = "getName()Ljava/lang/String;", at = @At("RETURN"), cancellable = true)
    private void pe$name(CallbackInfoReturnable<String> cir) {
        if (pe$root != null) cir.setReturnValue(pe$root.getName() + " [" + (pe$lane + 1) + "]");
    }

    @Inject(method = "writeToNBT(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$save(NBTTagCompound tag, CallbackInfo ci) {
        if (pe$root != null || pe$lanes.isEmpty()) return;
        NBTTagList lanes = new NBTTagList();
        for (CraftingCPUCluster lane : pe$lanes) {
            NBTTagCompound entry = new NBTTagCompound();
            lane.writeToNBT(entry);
            lanes.appendTag(entry);
        }
        tag.setTag("ProjectESplitCPUs", lanes);
    }

    @Inject(method = "readFromNBT(Lnet/minecraft/nbt/NBTTagCompound;)V", at = @At("RETURN"))
    private void pe$load(NBTTagCompound tag, CallbackInfo ci) {
        if (pe$root != null) return;
        NBTTagList lanes = tag.getTagList("ProjectESplitCPUs", 10);
        for (int i = 0; i < Math.min(lanes.tagCount(), pe$lanes.size()); i++)
            pe$lanes.get(i).readFromNBT(lanes.getCompoundTagAt(i));
    }

    @Inject(method = "updateStatus(Z)V", at = @At("HEAD"), cancellable = true)
    private void pe$childStatus(boolean updateGrid, CallbackInfo ci) {
        if (pe$root != null) ci.cancel();
    }

    @Inject(method = "destroy()V", at = @At("HEAD"), cancellable = true)
    private void pe$destroy(CallbackInfo ci) {
        if (pe$root != null) {
            isDestroyed = true;
            cpw.mods.fml.common.FMLCommonHandler.instance().bus().unregister(this);
            ci.cancel();
        } else if (!isDestroyed) {
            for (CraftingCPUCluster lane : pe$lanes) lane.destroy();
        }
    }

    // =========================================================================================================
    // W54 · 批量折叠：一次 pushPattern 携带 N 条配方（N 挂在 InventoryCrafting 上，见 InventoryCraftingMixin）
    //
    // 折叠的全部内容是"把 AE2 的记账整体乘上 f"：f 起始于该任务的剩余配方数，再按产物溢出、每一路材料的可用量、
    // 机器队列容量三处夹紧；然后材料抽取 ×f、耗电 ×f、waitingFor 记账 ×f、remainingOperations 与 TaskProgress
    // 各扣 f 而不是 1。所有注入点都落在 executeCrafting（695 me/cluster/implementations/CraftingCPUCluster.java
    // :745-971）之内，与既有 updateCraftingLogic 上的那套预算（pe$shareOperations / pe$budgetForAssembler /
    // pe$measure）不在同一个方法里，互不覆盖。
    //
    // 为什么把 TaskProgress 的步进并在 pushPattern 之后的 :922 处做：那里是 AE2 唯一处理"这条配方做完了"的地方，
    // 折叠要做的只是同一个动作乘 f，放在别处都得自己重算"这条配方到底成没成"。
    // =========================================================================================================

    @Shadow private MECraftingInventory inventory;
    @Shadow private int remainingOperations;
    @Shadow public abstract void postCraftingStatusChange(IAEItemStack diff);
    /** :160 的任务完成标记。用来保证 {@link #pe$completeIfArrived} 只补一次——completeJob 自己不看这个字段。 */
    @Shadow private boolean isComplete;
    /** :519 的私有方法。@Shadow 方法不能有方法体（Mixin 会以 "should not have a body" 拒收），所以声明成
     *  abstract：本类已经是 abstract，方法体由合并后的目标类提供。声明成 public 而不是 private，是因为 Java 9+
     *  不允许 private abstract；Mixin 按名字+描述符解析，声明的可见性不影响它指向目标类那个 private 方法
     *  （同一文件里 :353 的 postCraftingStatusChange 就是这么写的，已随上次构建正常加载）。 */
    @Shadow public abstract void completeJob();

    /** 当前任务还剩几条配方（:762 处那次 getKey() 对应的 TaskProgress.value），每批折叠的起点与上界。 */
    @Unique private long pe$left = 1L;
    /** 本次（任务, medium）尝试最终采用的折叠数；1 表示不折叠，行为与 W53 逐字节相同。 */
    @Unique private long pe$f = 1L;
    /** 当前 medium 是不是天璇自己的机器——容器返还归属的唯一判据，见 pe$machineOnly。 */
    @Unique private boolean pe$ours;
    /** 本次尝试是否真的折叠。所有乘法点共用的唯一开关：宁可某个点整体不动，也不要出现"材料按 f 抽、产物按 1 记"
     *  这种记账撕裂。 */
    @Unique private boolean pe$batch;
    /** :762 处的配方细节，供 :799（夹紧）与 :922（记账）使用；它在本轮里不会变，所以不需要跟着 medium 更新。 */
    @Unique private ICraftingPatternDetails pe$details;

    /** 本批欠条是不是已经由 {@link #pe$push} 在机器投递之前记下了（见 {@link #pe$prebook}）。天璇即时档装配线在
     *  pushPattern 内部就完成并投递（TileParallelAssembler:406-419 → :412 → :682），投递落在 695
     *  CraftingCPUCluster.java:868 与 :878 之间，所以欠条必须早记；:878 那一次就只剩"别重复记"这一件事。 */
    @Unique private boolean pe$prebooked;
    /** pe$prebook 这次真的记进去的那几笔（带着各自的数量），机器拒收时按原量撤回——不重算，避免与记账那次有偏差。 */
    @Unique private List<IAEItemStack> pe$booked = new ArrayList<>();
    /** 还有一张预记的欠条在外面（等机器到货）。只由 pe$prebook 置位，由 pe$unbook 与 pe$completeIfArrived 消费。 */
    @Unique private boolean pe$awaiting;

    // =====================================================================================================
    // W57 · TaskProgress 的访问通道：@Accessor（mixin 应用期校验）取代反射（运行期静默失败）
    //
    // W54 用 java.lang.reflect 读 CraftingCPUCluster$TaskProgress.value，失败时"永久降级成每次 f=1"——不崩、不报、
    // 只是折叠再也没生效，实机表现为"578 次/tick 一直做不完"。现在改成：
    //   1) {@link TaskProgressAccessorMixin}（同级目录、独立文件、@Mixin(targets = "…$TaskProgress")）用
    //      {@code @Accessor("value")} 声明 get/set。字段名与类型在 mixin 应用期（启动时）校验，AE2 一旦改名就是
    //      InvalidAccessorException 的硬失败，而不是运行期一句"读不到，算了"。
    //   2) 这里只做 {@code instanceof} + 接口调用，不写反射；mixin 没合上（或运行环境拒绝加载该接口，见下）时仍然
    //      降级成 f=1，但**一定**打一条带原因的日志（pe$reason），不再静默。
    //
    // 为什么用 instanceof 而不是直接强转：accessor mixin 是接口式 mixin，它的类型必须在运行期加载。1.7.10 的
    // Mixin（GTNH/UniMixins 的 MixinProcessor.getInvalidClassError）对"mixin 包里的类被直接引用"有专门的拦截，
    // 最坏情况是 IllegalClassLoadError。science 在完全相同的目标类上做过同样的事（science
    // mixins/late/AppliedEnergistics/MixinCraftingCPUCluster.java:344-352 的 AccessorTaskProgress，运行期由注入点里
    // 的 checkcast 加载），所以这条路是可行的；但既然"黑屏两次"过，这里就用 try/catch 把加载失败收在本地：
    // 一旦加载不了，置 pe$accessorBroken 并打一次日志，此后不再重试、也绝不抛出去。
    // =====================================================================================================
    /** accessor 通道被判定不可用（mixin 没合上 / 接口加载不了）：此后一律 f=1，且只报一次警。 */
    @Unique private static boolean pe$accessorBroken;

    // -----------------------------------------------------------------------------------------------------
    // W57 · 折叠链路诊断：每一条"折叠降级"都留痕
    //
    // 默认开；关掉用 -Dprojecte.foldDiag=false（本任务的授权文件里没有配置类，所以走系统属性而不是 PEConfig）。
    // -----------------------------------------------------------------------------------------------------
    // 惰性实例字段而不是静态常量：非常量的静态初始化要 Mixin 去合 <clinit>，能在 mixin 里少一个变量就少一个。
    @Unique private boolean pe$diagSet;
    @Unique private boolean pe$diagOn;

    @Unique private boolean pe$diag() {
        if (!pe$diagSet) {
            pe$diagSet = true;
            pe$diagOn = !"false".equalsIgnoreCase(System.getProperty("projecte.foldDiag", "true"));
        }
        return pe$diagOn;
    }
    /** 周期汇总窗口：1200 tick ≈ 60 s（服务端 tick 按 20/s 算）。 */
    private static final long PE_FOLD_DIAG_WINDOW_MS = 60_000L;
    /** 每条降级原因只报一次的位掩码。不用 EnumSet：枚举是"mixin 包里的顶层类型"，而那个包只允许 @Mixin。 */
    private static final int PE_R_SELECT = 1;
    private static final int PE_R_ACCESSOR = 1 << 1;
    private static final int PE_R_MEDIUM = 1 << 2;
    private static final int PE_R_TIER = 1 << 3;
    private static final int PE_R_MATERIAL = 1 << 4;
    private static final int PE_R_QUEUE = 1 << 5;
    private static final int PE_R_POWER = 1 << 6;
    private static final int PE_R_CARRIER = 1 << 7;
    private static final int PE_R_REJECTED = 1 << 8;
    private static int pe$reported;
    private static boolean pe$booted;
    private static boolean pe$enabledLogged;
    /** 本 CPU 的汇总窗口起点（0 = 还没开始）；下面五个是窗口内的样本。 */
    @Unique private long pe$diagStart;
    @Unique private long pe$diagPushes;
    @Unique private long pe$diagFolds;
    @Unique private long pe$diagSingles;
    @Unique private long pe$diagMin = Long.MAX_VALUE;
    @Unique private long pe$diagMax;
    @Unique private double pe$diagSum;

    /**
     * :762 处的 {@code craftingEntry.getKey()}（本方法内第二次、也是真正给 details 赋值的那次；:754 那次在
     * "任务已经做完、要删掉"的分支里，序号 0）。
     *
     * <p>对应 science getKeyR（science MixinCraftingCPUCluster.java:63-81）的"在开头算出这个任务还剩多少条配方"。
     * science 是在这里把 {@code entry.getValue().getValue()} 存进一个 @Share 变量；我们用同一个位置存进 pe$left 与
     * pe$details。science 顺手算了一个 max(outputs) 的局部变量然后就扔掉了（:70-75），这里不用。
     *
     * <p>为什么不生效会坏事：pe$left 停在上一轮的值，pe$details 是上一轮的任务——夹紧会按别的配方的材料去算
     * f，于是按 f 抽走的材料和机器真的收下的配方对不上，轻则少抽（凭空产出），重则负库存。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Ljava/util/Map$Entry;getKey()Ljava/lang/Object;", ordinal = 1))
    private Object pe$selectTask(Map.Entry<ICraftingPatternDetails, ?> entry) {
        pe$details = entry.getKey();
        pe$ours = false;
        pe$batch = false;
        pe$left = pe$taskLeft(entry.getValue());
        pe$f = pe$left;
        return pe$details;
    }

    /**
     * :799 处的 {@code medium.isBusy()}：识别 medium、并按 f 夹紧（science executeCraftingI，science
     * MixinCraftingCPUCluster.java:87-125，挂在同一个位置 {@code ICraftingMedium;isBusy()Z} 之后）。
     *
     * <p>三个条件全都要：{@code instanceof TileParallelAssembler}（只折自己的机器）、{@code isAssemblyLine()}
     * （metered 档现在根本进不了 mediums，但那是别人随时会改的门）、{@code !isBusy()}（忙就不推，也就不折）。
     *
     * <p>夹紧顺序是有意的：先按"一条配方乘 f 不会溢出 long"夹，再按机器队列容量夹，最后才按材料可用量夹——材料
     * 夹紧要做的是一次 SIMULATE，能省就省，放在可能把它一次砍到 1 的条件之后最省。
     *
     * <p>为什么不生效会坏事：pe$batch 永远为假，后面每个乘法点都退化成原版，也就是"机器收 f 条、AE2 记 1 条"的
     * 半折叠——材料只抽一条、机器却产出 f 条，等于复制。所以这个点与下面每个乘法点必须同生同死。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingMedium;isBusy()Z"))
    private boolean pe$foldMedium(ICraftingMedium medium) {
        final boolean busy = medium.isBusy();
        pe$ours = false;
        pe$batch = false;
        pe$f = pe$left;
        // 上一批的预记状态在这里作废：只有 pe$push 这一次真的记过，:878 才允许跳过。两个注入点万一没同时生效，
        // 后果要是"多记一张欠条"，不能是"漏记"——漏记正是这台 CPU 现在挂死的那个样子。
        pe$prebooked = false;
        pe$booked.clear();
        pe$diagBoot();
        // 忙的 medium 与"不是我们的机器"都是正常分流，不是降级：原版路径逐字节保留（busy 时提前返回，pe$ours 保持 false，
        // 因为容器返还的归属判定 pe$machineOnly 只认真正要接这一批的机器）。
        if (busy) return busy;
        if (!(medium instanceof TileParallelAssembler)) {
            pe$reportMedium(medium);
            return busy;
        }
        pe$ours = true;
        if (!((TileParallelAssembler) medium).isAssemblyLine()) {
            if (pe$need(PE_R_TIER)) pe$reason(PE_R_TIER, "折叠未启用 b：medium " + medium.getClass().getName()
                    + " 是天璇装配线但不是即时档（isAssemblyLine()=false，见 TileParallelAssembler:294），不折叠");
            return busy;
        }
        if (pe$details == null) {
            if (pe$need(PE_R_SELECT)) pe$reason(PE_R_SELECT,
                    "折叠未启用 a：pe$selectTask 没触发（:762 那次 getKey() 的重定向没跑到），"
                            + "pe$details 为 null、pe$left 停在 1，整条链路按 f=1 跑");
            return busy;
        }
        pe$f = pe$foldSize(pe$details);
        pe$batch = pe$f > 1L;
        if (pe$batch) pe$noticeEnabled(pe$f);
        return busy;
    }

    /**
     * f 的三道夹紧。第一道防自己乘爆 long，第二道防机器拒收（拒收是"永远等不到"，见 TileParallelAssembler:435-437
     * 的 admitsQuantity 与 :88 的 MAX_QUEUED_ITEMS：队列非空时超过上限的批次永远进不去），第三道是 science :105-122
     * 的材料夹紧。
     *
     * <p>与 science :103-104 的差别：science 只按 {@code Long.MAX / outputs[0].size} 夹产物侧，材料侧则是把请求量设成
     * f 本身（{@code input.copy().setStackSize(size)}，:108-112），也就是"能不能给我 f 个"而不是"能不能给我
     * f × 单次用量 个"——一次要 2 个石头的配方会被高估一倍，真正抽取时抽不满，于是产出照样按 f 记。这里两边都按
     * 单次用量乘上去，抽不满就按"已经够做几条"往下取整，宁可少折不可多记。
     *
     * <p>为什么不生效会坏事：f 超过材料可用量时，:836 的真实抽取只拿到一部分（MECraftingInventory 会照实返回），
     * 而 :868 的机器仍然按 f 收下——差额就是凭空产出的物品，也就是账上的负库存。
     */
    @Unique private long pe$foldSize(ICraftingPatternDetails details) {
        final IAEItemStack[] outputs = details.getCondensedOutputs();
        if (outputs == null || outputs.length == 0) return 1L;
        long perCraft = 1L;
        for (IAEItemStack out : outputs) {
            if (out != null && out.getStackSize() > perCraft) perCraft = out.getStackSize();
        }
        long f = Math.min(pe$left, Long.MAX_VALUE / perCraft);
        final IAEItemStack[] inputs = details.getCondensedInputs();
        if (inputs != null) {
            for (IAEItemStack in : inputs) {
                if (in != null) f = Math.min(f, Long.MAX_VALUE / Math.max(1L, in.getStackSize()));
            }
        }
        f = Math.min(f, Math.max(1L, TileParallelAssembler.MAX_QUEUED_ITEMS / perCraft));
        if (f <= 1L) {
            if (pe$need(PE_R_QUEUE)) pe$reason(PE_R_QUEUE, "折叠降级 g：f 被上界夹到 " + f + "（剩余配方 " + pe$left + "，单条产物 " + perCraft
                    + "，队列上限 " + TileParallelAssembler.MAX_QUEUED_ITEMS + "），本批不折叠");
            return 1L;
        }
        if (inputs == null) return f;
        for (IAEItemStack in : inputs) {
            if (in == null) continue;
            final long size = Math.max(1L, in.getStackSize());
            final long need = size > Long.MAX_VALUE / f ? Long.MAX_VALUE : size * f;
            final IAEItemStack have = this.inventory
                    .extractItems(in.copy().setStackSize(need), Actionable.SIMULATE, this.machineSrc);
            final long got = have == null ? 0L : have.getStackSize();
            if (got >= need) continue;
            f = got / size;
            if (f <= 1L) {
                if (pe$need(PE_R_MATERIAL)) pe$reason(PE_R_MATERIAL, "折叠降级 c：材料 SIMULATE 夹紧 → f=" + f + "（单条用量 " + size
                        + "，本批请求 " + need + "，实际可用 " + got + "），本批不折叠");
                return 1L;
            }
        }
        return f;
    }

    /**
     * :820（SIMULATE）与 :869（MODULATE）两处 {@code eg.extractAEPower(sum, ...)}：按 f 倍付钱（science
     * extractAEPowerR，science MixinCraftingCPUCluster.java:130-155，同一个 target，不带 ordinal 所以两处都过手）。
     *
     * <p>:820 是"电够不够做这一条"的试探，所以在这里把 f 按"电够做几条"往下压（{@code have / amount} 直接取整，
     * 比 science :143 的 {@code o / sum * f} 少一次浮点往返），压到 1 就整体退回不折叠。
     * 【:869 只付钱、不改 f】：材料在 :836 已经按当时的 f 抽走了，若在 :869 再压 f，就会出现"按大 f 抽料、按小 f
     * 记账"的差额——那正是负库存的方向。同一 tick 内电网不会被别人抽走（:820 刚 SIMULATE 过），所以这条分支实际上
     * 走不到；真走到了 AE2 的 extractAEPower 本身也只付到能付的为止，是原版就有的行为。
     *
     * <p>为什么不生效会坏事：机器收 f 条、只付 1 条的电，等于白送 (f-1) 份电，并且电网记账与配方进度脱钩。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/energy/IEnergyGrid;extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"))
    private double pe$power(IEnergyGrid eg, double amount, Actionable mode, PowerMultiplier multiplier) {
        if (!pe$batch || amount <= 0.0D) return eg.extractAEPower(amount, mode, multiplier);
        final double total = amount * (double) pe$f;
        if (!(total > amount)) return eg.extractAEPower(amount, mode, multiplier);
        if (mode != Actionable.SIMULATE) return eg.extractAEPower(total, mode, multiplier);
        final double have = eg.extractAEPower(total, Actionable.SIMULATE, multiplier);
        if (have >= total - 0.01D) return have;
        final long reduced = (long) (have / amount);
        if (reduced <= 1L) {
            pe$f = 1L;
            pe$batch = false;
            if (pe$need(PE_R_POWER)) pe$reason(PE_R_POWER, "折叠降级 f：电网 SIMULATE 只给 " + (long) have
                    + " AE / 本批要 " + (long) total + " AE，f 压到 1（本批按一条做）");
            return eg.extractAEPower(amount, Actionable.SIMULATE, multiplier);
        }
        pe$f = reduced;
        if (pe$need(PE_R_POWER)) pe$reason(PE_R_POWER, "折叠降级 f：电网 SIMULATE 只给 " + (long) have
                + " AE / 本批要 " + (long) total + " AE，f 由 " + pe$left + " 压到 " + reduced);
        return eg.extractAEPower(amount * (double) reduced, Actionable.SIMULATE, multiplier);
    }

    /**
     * :836 处 {@code this.inventory.extractItems(ias, MODULATE, machineSrc)}：请求量 ×f（science extractItemsR，
     * science MixinCraftingCPUCluster.java:159-172）。本方法里只有这一处对 extractItems 的调用——canCraft /
     * getExtractItems 里的那几处（695 :589-628）在别的方法里，不在本注入点的射程内，所以既不带 ordinal 也不会误伤。
     *
     * <p>为什么不生效会坏事：材料只抽一条，机器却按 f 收下并产出 f 条——直接复制物品，这是折叠里最危险的一个点。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/MECraftingInventory;extractItems(Lappeng/api/storage/data/IAEItemStack;Lappeng/api/config/Actionable;Lappeng/api/networking/security/BaseActionSource;)Lappeng/api/storage/data/IAEItemStack;"))
    private IAEItemStack pe$extract(MECraftingInventory me, IAEItemStack request, Actionable mode, BaseActionSource src) {
        if (!pe$batch || request == null) return me.extractItems(request, mode, src);
        return me.extractItems(request.copy().setStackSize(pe$scale(request.getStackSize())), mode, src);
    }

    /**
     * :868 处 {@code medium.pushPattern(details, craftingInventory)}：把 f 写进 N 的载体再推（science pushPatternR，
     * science MixinCraftingCPUCluster.java:302-313）。
     *
     * <p>写法是"先写载体、再读回、把读回的值交给机器"：载体是 pushPattern 的实参，物理上不可交错，所以交给机器的
     * 数一定等于写进这张表的数；机器侧的 setAssemblerSize 只是投递通道（TileParallelAssembler:311-321，read-once
     * 且同一个 tick 才认），拿不到载体时（载体 mixin 在某个运行环境里没合上）退回用 pe$f，折叠不会因此失效，只是
     * 少了那层"读回"的保证。机器自己的 javadoc（:166-168）也把"挂到 InventoryCrafting 参数上才是唯一不可交错的
     * 载体、机器侧的字段只能靠顺序"写成了定论，与本类"先写载体、再读回、把读回的值交给机器"的写法一致。
     *
     * <p>只对天璇自己的机器做这件事：别的 medium 的 pushPattern 是"一条配方一次"，给它写 f 没有任何人能读，而
     * 台面里的堆叠已经是 f 倍——那才是真正的错。
     *
     * <p>为什么不生效会坏事：机器的 N 一直是 1，它只做一条，而 AE2 按 f 记账（材料抽了、进度扣了、产物记了），
     * 于是任务以 f 倍速"完成"却只产出 1 条——比双发更糟，是净损失。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingMedium;pushPattern(Lappeng/api/networking/crafting/ICraftingPatternDetails;Lnet/minecraft/inventory/InventoryCrafting;)Z"))
    private boolean pe$pushPublishing(ICraftingMedium medium, ICraftingPatternDetails details,
        InventoryCrafting table) {
        // W66：pushPattern 期间把本 CPU 挂到线程本地（NcSlotLease.PUSHING），样板仓侧的 NC 门禁才拿得到"该取消谁"。
        // 样板仓从 ICraftingMedium 看不到 CPU，而这正是它唯一需要 CPU 的地方；finally 保证无论下面走哪条 return，
        // 都不会把一台 CPU 留在线程里。折叠/天璇装配线的判断全部原样留在 pe$push，本包装不改动任何一条。
        NcSlotLease.beginPush((CraftingCPUCluster) (Object) this);
        try {
            return pe$push(medium, details, table);
        } finally {
            NcSlotLease.endPush();
        }
    }

    private boolean pe$push(ICraftingMedium medium, ICraftingPatternDetails details, InventoryCrafting table) {
        final boolean ours = medium instanceof TileParallelAssembler;
        // 只有即时档装配线会在 pushPattern 内部就把产物注进网络（TileParallelAssembler:406-419 的 tier.instant 分支
        // → :412 push(job, true) → :620 injectIntoGrid → :682 network.injectItems）。metered 档收到 side==null 的
        // 推送在 :354 就拒收，根本走不到投递，因此也没有"欠条晚于投递"的顺序问题。
        final boolean line = ours && ((TileParallelAssembler) medium).isAssemblyLine();
        pe$prebooked = false;
        pe$booked.clear();
        if (!pe$batch || !ours) {
            // 折叠没生效时的 push 同样计入汇总（记成 f==1）：否则"一直 f=1"时汇总一条都不会打，又变回静默。
            if (ours) pe$sample(1L);
            // f==1 同样是"在 pushPattern 内部投递"，欠条照样要早记；数量就是单条产出。
            if (line) pe$prebooked = pe$prebook(details, 1L);
            final boolean plain = medium.pushPattern(details, table);
            if (!plain && pe$prebooked) pe$unbook();
            return plain;
        }
        final TileParallelAssembler tile = (TileParallelAssembler) medium;
        long n = pe$f;
        if (table instanceof CarryN) {
            final CarryN carrier = (CarryN) table;
            carrier.pe$assemblerSize(n);
            n = carrier.pe$assemblerSize();
        } else if (pe$need(PE_R_CARRIER)) {
            pe$reason(PE_R_CARRIER, "折叠降级 d：CarryN 载体没合上（InventoryCraftingMixin 未生效），"
                    + "N 只剩机器侧 setAssemblerSize 这一条通道（同 tick 才认，见 TileParallelAssembler:311-321）");
        }
        tile.setAssemblerSize(n);
        // 欠条必须早于 pushPattern。机器在 pushPattern 内部就把这批货注进网络，网络随即问这台 CPU 的 canAccept
        // （CraftingCPUCluster:348-356；PE-SETTLE 的"路由拒收"正是这次询问），而 :878 是 pushPattern **返回之后**
        // 才记欠条——晚了一步，那次询问只能得到 false，货按 NetworkInventoryHandler 的路由落进普通仓储，留下的
        // 欠条再也等不到到货：finalOutput 不递减（:419/:425），completeJob 不触发（:426），任务永不释放。
        if (line) pe$prebooked = pe$prebook(details, n);
        final boolean pushed = tile.pushPattern(details, table);
        if (!pushed) {
            // 机器一条也没收下 ⇒ 一条也没产出，预记的欠条必须原量撤回，否则就是一张兑现不了的白条。
            if (pe$prebooked) pe$unbook();
            if (n > 1L && pe$need(PE_R_REJECTED)) {
                pe$reason(PE_R_REJECTED, "折叠降级 e：机器没收下折叠批次 n=" + n + "（pushPattern 返回 false），"
                        + "机器侧 takeAssemblerSize 读到的仍是 1，本批只按 1 条记账");
            }
            // 拒收都发生在 takeAssemblerSize 之前（TileParallelAssembler:351/:353/:354/:375 四处早退），于是这个 N
            // 还挂在机器上、且 tick 戳是"当前 tick"。同 tick 里若再来一次 f=1 的 push，它会白拿一个折叠批次（机器做
            // N 条、AE2 只记 1 条 = 复制）。清成 1 就把这条缝补上：takeAssemblerSize 读到 1 与"没设过"完全等价。
            tile.setAssemblerSize(1L);
        }
        pe$sample(n);
        return pushed;
    }

    /**
     * :878 处 {@code this.waitingFor.add(outputItemStack.copy())}：产物记账 ×f（science addR，science
     * MixinCraftingCPUCluster.java:250-263）。本方法里 IItemList.add 只有两处——:878（产物）与 :911（容器返还），
     * 所以 ordinal 0 就是产物那一次；:152 的 {@code list.add(DimensionalCoord)} 走的是 java.util.List#add，描述符
     * 不同，不在射程内。
     *
     * <p>为什么必须乘：waitingFor 是 CPU 对请求方的"货已备好"的欠条，:404-406 收到实物时按同一张欠条核销。机器按
     * f 条投递实物、这里只记 1 条，则请求方只能拿到 1 条，剩下的 (f-1) 条落到仓储里——任务永远凑不齐，会挂住。
     *
     * <p>为什么不生效会坏事：同上，且是"半数落地"的静默错账（不崩、不报警，只是产物少了）。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/data/IItemList;add(Lappeng/api/storage/data/IAEStack;)V", ordinal = 0))
    private void pe$addOutput(IItemList<IAEItemStack> list, IAEStack<IAEItemStack> stack) {
        // 这一批的欠条已经由 pe$push 在机器投递之前记下了（见 pe$prebook）。这里再记一次就是把同一批货记成两份
        // 欠条：请求方被喂两倍，finalOutput 却只减一次。不是天璇即时档（下面 pe$prebooked 为假）就照原样记一次。
        if (pe$prebooked) return;
        if (pe$batch && stack != null) stack.setStackSize(pe$scale(stack.getStackSize()));
        list.add((IAEItemStack) stack);
    }

    /**
     * :879 处 {@code this.postCraftingStatusChange(outputItemStack.copy())}：状态变更 ×f（science
     * postCraftingStatusChangeR，science MixinCraftingCPUCluster.java:268-281）。本方法里两处调用，ordinal 0 是产物
     * 那次（:912 的容器返还那次由 pe$machineOnly 直接掐掉，见下）。
     *
     * <p>为什么不生效会坏事：不算错账，但合成监视器/请求方 watcher 拿到的可用量是 1 条的量，与真实进度差 f 倍，
     * 界面上会看到"明明做完了却还显示缺料"。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Lappeng/me/cluster/implementations/CraftingCPUCluster;postCraftingStatusChange(Lappeng/api/storage/data/IAEItemStack;)V", ordinal = 0))
    private void pe$status(CraftingCPUCluster self, IAEItemStack diff) {
        if (pe$batch && diff != null) diff.setStackSize(pe$scale(diff.getStackSize()));
        postCraftingStatusChange(diff);
    }

    /**
     * :922 处 {@code craftingEntry.getValue().value--} 前面那次 {@code getValue()}（本方法第四次读，ordinal 2：:753、
     * :795 读的是"做完没"，:923 读的是"扣完还做不做"）。
     *
     * <p>等价于 science getValueR（science MixinCraftingCPUCluster.java:318-333）：{@code remainingOperations -= f-1}
     * 与 {@code TaskProgress -= f-1}——后面 AE2 自己还会各减 1，合起来正好是 f。两个减法都不能漏：
     * <ul>
     *   <li>TaskProgress 漏减：任务的剩余条数只掉 1，而机器已经收下 f 条 ⇒ CPU 会按同样的 f 再推 (f-1) 次，
     *       无限产出直到材料抽干——这就是"无限产出"。</li>
     *   <li>remainingOperations 漏减：本 tick 的预算被一件 f 条的事只花掉 1，循环会继续往下推，预热预算彻底失去
     *       意义（漏得越多，粒度越假）。</li>
     * </ul>
     *
     * <p>remainingOperations 用 {@code Math.max(0, ...)} 而不是任其变负：:928 只在 {@code == 0} 时提前返回（"预算用光，
     * 剩下的下个 tick 再说"）。让它变负就等于跳过这个出口，do-while 会带着负预算继续推下一条配方；夹到 0 则与
     * 原版"预算刚好用光"的那条路径完全同形。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Ljava/util/Map$Entry;getValue()Ljava/lang/Object;", ordinal = 2))
    private Object pe$consumeTask(Map.Entry<ICraftingPatternDetails, ?> entry) {
        final Object task = entry.getValue();
        if (!pe$batch || pe$f <= 1L) return task;
        final TaskProgressAccessorMixin progress = pe$progress(task);
        if (progress == null) return task;
        final long extra = pe$f - 1L;
        progress.setValue(progress.getValue() - extra);
        remainingOperations = extra >= Integer.MAX_VALUE ? 0 : Math.max(0, remainingOperations - (int) extra);
        // pe$left 也要跟着走：它是 :799 那道夹紧的起点，而 :953 的 do-while 会在同一个 tick 里把同一条配方再推一次
        // （:933 BLOCKING 才 break）。不跟着减，第二推的夹紧起点就还是"这一批之前"的剩余量，材料够的时候会折过头，
        // 把任务进度扣成负数、多产出一批没人要的东西。
        pe$left = Math.max(1L, pe$left - pe$f);
        return task;
    }

    /**
     * :907 处 {@code Platform.getContainerItem(...)}：推给天璇机器的配方，容器返还的责任完全交给机器，AE2 这一段
     * （695 :901-915 的循环体）不再产生任何记账——返回 null 之后 :908 的 {@code if (output != null)} 直接不成立，
     * 于是 :910 postChange、:911 waitingFor.add、:912 postCraftingStatusChange 三个动作全部不发生。这是本任务要修的
     * R1（双发）。
     *
     * <p>为什么不会让 CPU 缺料、也不会让 CPU 以为物品丢了：
     * <ol>
     *   <li>这一段只碰 waitingFor（欠条）与两个通知，从不碰 {@code this.inventory}（材料缓冲）与 {@code tasks}
     *       （剩余配方）。材料在 :836 就已经抽走、机器也已经按 f 收下，返还物从来不是"当前配方的材料"。</li>
     *   <li>物理的返还物由机器自己投递进网络（TileParallelAssembler:641-664，真正写进去的是 :657 的
     *       {@code network.injectItems}，写向 storage grid 的 item inventory），是真实存在的物品，只是不再被记成
     *       本 CPU 欠某人的货。也正因为那一次写进的是仓储、不是本 CPU 的 inventory，waitingFor 上的欠条没有对应的
     *       "到货"来核销（核销只发生在 :400-406 的 injectItems 里）——留着它就是一张兑现不了却能被请求方兑现的白条。</li>
     *   <li>跳过只会让 waitingFor 变短。:1202 的 isBusy = hasRemainingTasks() || !waitingFor.isEmpty() 因此只会更早
     *       变假，不可能因为跳过而挂住；一个永远不会被核销的欠条才是挂住的原因，而我们恰恰是在删掉它。</li>
     *   <li>必须跳过的另一个理由：机器侧的返还物是 folded 过的 N 倍，而 AE2 这里连 ×f 都没有（science 也没有，它的
     *       addR 只乘 ordinal 0 那一次），两份账本来就对不上；而且台面里的堆叠已经是 f 倍，Platform.getContainerItem
     *       对"没有容器物品且 stackSize>1"的堆叠会走 695 util/Platform.java:1657-1661 的"退还整叠余量"分支（它还会
     *       就地改小传进去的那个堆叠），凭空多记没人付过钱的东西——机器侧早就为同一个坑绕开了 Platform
     *       （TileParallelAssembler:522-530，理由写在 :506-519）。</li>
     * </ol>
     *
     * <p>@Redirect 换掉的是"取容器物品"这个动作本身，:902-905 的 firePlayerCraftingEvent 原样保留（一次折叠推送
     * 记一次玩家合成事件，与"一次 push 就是一次合成动作"一致）。不是天璇的机器时走 Platform.getContainerItem 原样，
     * 包括它对堆叠的副作用，其它 medium 的行为逐字节不变。
     */
    @Redirect(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At(value = "INVOKE",
            target = "Lappeng/util/Platform;getContainerItem(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/item/ItemStack;"))
    private ItemStack pe$machineOnly(ItemStack slot) {
        return pe$ours ? null : Platform.getContainerItem(slot);
    }

    /**
     * 按当前的折叠数放大一个计数，超过 <b>int</b> 就夹住。所有乘法点共用，保证放大逻辑只有一处。
     *
     * <p>夹在 {@link Integer#MAX_VALUE} 而不是 {@code Long.MAX_VALUE}：这些数最终都写进 AE 的栈大小，而 AE 在
     * 若干转换点上按 int 处理（{@code ItemStack#setStackSize(int)} 就是其中一处）。夹到 {@code Long.MAX_VALUE}
     * 之后一过 int 就变负，账本上留下 {@code 剩余 x-2147483646} 这种数——那个剩余量永远不会收敛到 0，合成 CPU
     * 就一直认为还有活没干完，服务端 tick 被它拖住。1e21 并行下的实测日志就是这样挂住的。窄到 int 上限只是少报，
     * 负数会让整个存档卡死。</p>
     */
    @Unique private long pe$scale(long size) {
        return pe$times(size, pe$f);
    }

    /** pe$scale 的显式倍率版：预记欠条用的是"这次交给机器的条数 n"而不是当前 pe$f，两者在折叠生效时相等
     *  （n 就是 pe$f，CarryN 载体读回的也是刚写进去的同一个数），所以账目与改前逐字节相同，只是记的时间提前。 */
    @Unique private long pe$times(long size, long n) {
        if (size <= 0L || n <= 0L) return 0L;
        if (n == 1L) return Math.min(size, (long) Integer.MAX_VALUE);
        // Same ceiling as pe$scale and for the same reason: this number becomes an AE stack size, and AE turns anything
        // above Integer.MAX_VALUE into a negative count at its int conversion points.
        return size > Integer.MAX_VALUE / n ? Integer.MAX_VALUE : size * n;
    }

    /**
     * 在机器投递**之前**把本批产物的欠条记进 waitingFor，数量与 :878 那条老路完全一致（单条产出 × n）。
     *
     * <p>为什么必须早记：天璇即时档装配线在 pushPattern 内部完成并投递（TileParallelAssembler:406-419 → :412 →
     * :620 → :682），于是网络对这台 CPU 的 canAccept 询问（CraftingCPUCluster:348-356，由 NetworkInventoryHandler
     * 在写进任何 IMEInventory 之前发出）落在 695 CraftingCPUCluster.java:868 与 :878 之间。:878 记的欠条晚了一步：
     * 那次询问只能得到 false，产物落到普通仓储，而留下来的欠条再也等不到到货——finalOutput 不递减，任务不释放。
     *
     * <p>数量口径刻意与 :878 的 pe$addOutput 用同一个乘法（单条产出 × n，n 在折叠生效时就是 pe$f）：这个改动只
     * 挪动记账的**时刻**，不动任何数字。
     *
     * @return 真的记下了才返回 true；拿不到产物清单（details 为 null 或没有 condensed outputs）时返回 false，
     *         此时 :878 那条老路照旧记一次——宁可晚记，也绝不漏记
     */
    @Unique private boolean pe$prebook(ICraftingPatternDetails details, long n) {
        final IAEItemStack[] outputs = details == null ? null : details.getCondensedOutputs();
        if (outputs == null || outputs.length == 0) return false;
        for (IAEItemStack output : outputs) {
            if (output == null) continue;
            final IAEItemStack owed = output.copy();
            owed.setStackSize(pe$times(output.getStackSize(), n));
            this.waitingFor.add(owed);
            pe$booked.add(owed);
        }
        if (pe$booked.isEmpty()) return false;
        pe$awaiting = true;
        return true;
    }

    /** 机器拒收（= 一条也没产出）时把这次预记的欠条按原量撤回，条数用记账时存下来的那一份，不在这里重算。
     *  撤到 0 的条目不会变成把 isBusy 顶成 true 的僵尸：AE2 的迭代器边走边清非 meaningful 的条目
     *  （MeaningfulItemIterator:28-41，判据是 AEStack:111-113），与"欠条被正常核销到 0"完全同一条路径。 */
    @Unique private void pe$unbook() {
        for (IAEItemStack owed : pe$booked) {
            final IAEItemStack record = this.waitingFor.findPrecise(owed);
            if (record != null) record.decStackSize(owed.getStackSize());
        }
        pe$booked.clear();
        pe$prebooked = false;
        pe$awaiting = false;
    }

    /**
     * executeCrafting 的出口（:930 的提前 return 与 :971 的正常 return 都过这里）：把"货已经全部到账、但 completeJob
     * 被 :520 的闸门挡住"的那一次补完。
     *
     * <p>为什么需要补：欠条早记之后（见 {@link #pe$prebook}），机器在 pushPattern 内部就把整批货投进网络，:419 立刻
     * 把 finalOutput 减到 0 并调用 :426 的 completeJob——可那一刻本 tick 的 TaskProgress 还没扣（:922 在 :868 之后），
     * :520 的 {@code if (this.hasRemainingTasks()) return;} 必然早退；而任务扣完变 0 之后，下个 tick 的
     * updateCraftingLogic 会在 :701 {@code this.tasks.isEmpty()} 直接 return，completeJob 再没有第二次机会。于是
     * 请求方的 CraftingLink 永远不 markDone：finalOutput 归零了，任务照样不释放。
     *
     * <p>这里在出口（:922 的递减已经做完）重问一次 AE2 自己的闸门：completeJob 开头就是那道
     * {@code hasRemainingTasks()} 检查，它同时把 value<=0 的表项清掉（:1194-1199），所以"真做完了"才往下走、
     * "还有活"照原样返回——与 :426 的那一次等价，只是晚了几行。{@code isComplete} 保证只补一次：completeJob 自己不读
     * 这个字段，第二次进来只会白吼一遍完成监听器。
     */
    @Inject(method = "executeCrafting(Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At("RETURN"))
    private void pe$completeIfArrived(IEnergyGrid eg, CraftingGridCache cc, CallbackInfo ci) {
        if (!pe$awaiting || isComplete) return;
        if (this.finalOutput == null || this.finalOutput.getStackSize() > 0L) return;
        pe$awaiting = false;
        completeJob();
    }

    /**
     * 该任务表项还剩几条配方（{@code CraftingCPUCluster$TaskProgress.value}）。拿不到就退化成 1 = 这一批不折叠，
     * 但一定会留下 reason a2 的日志。
     */
    @Unique private long pe$taskLeft(Object task) {
        final TaskProgressAccessorMixin progress = pe$progress(task);
        if (progress == null) return 1L;
        final long left = progress.getValue();
        return left > 0L ? left : 1L;
    }

    /**
     * {@code Object}（= tasks 表项的 value）→ accessor 视图。整段由 try/catch 包住：接口式 mixin 的类型要在运行期
     * 加载，而 1.7.10 的 Mixin 对"mixin 包里的类被直接引用"有专门拦截（MixinProcessor.getInvalidClassError 的三条
     * 消息：已登记的 mixin / accessor mixin / 包内其它类）。science 在同一目标类上用同样的写法跑得起来，但万一某个
     * 运行环境拒载，这里只置 pe$accessorBroken 并报一次，绝不把 Error 抛进 AE2 的合成循环。
     */
    @Unique private TaskProgressAccessorMixin pe$progress(Object task) {
        if (pe$accessorBroken || task == null) return null;
        try {
            if (task instanceof TaskProgressAccessorMixin) return (TaskProgressAccessorMixin) task;
            pe$noteAccessorBroken(task, null);
        } catch (Throwable t) {
            pe$noteAccessorBroken(task, t);
        }
        return null;
    }

    /** accessor 通道判定不可用：只报一次，此后每次调用都在 pe$progress 开头短路。 */
    @Unique private void pe$noteAccessorBroken(Object task, Throwable t) {
        pe$accessorBroken = true;
        if (!pe$need(PE_R_ACCESSOR)) return;
        pe$reason(PE_R_ACCESSOR, "折叠未启用 a2：拿不到 TaskProgress 的 accessor（"
                + (task == null ? "null" : task.getClass().getName()) + " 不是 TaskProgressAccessorMixin 实例"
                + (t == null ? "" : "：" + t) + "），剩余配方数读不到，f 固定 1；该通道已标记不可用，此后不再重试");
    }

    // ---------------------------------------------------------------------------------------------------
    // 诊断实现：去重位掩码、一次性开机行、一次成功行、周期汇总
    // ---------------------------------------------------------------------------------------------------

    /** 这条原因还没报过（且诊断开着）。调用点先问它，消息字符串就不会每次 push 都拼一遍。 */
    @Unique private boolean pe$need(int bit) {
        return pe$diag() && (pe$reported & bit) == 0;
    }

    /** 打一条原因并占位。每条原因全会话只出现一次。 */
    @Unique private void pe$reason(int bit, String message) {
        pe$reported |= bit;
        if (!pe$diag()) return;
        PELogger.getLogger().info("[W57-fold] " + message);
    }

    @Unique private void pe$diagBoot() {
        if (!pe$diag() || pe$booted) return;
        pe$booted = true;
        PELogger.getLogger().info("[W57-fold] 折叠链路诊断开启（-Dprojecte.foldDiag=false 关闭）。链路与注入点："
                + "getKey#1:762 → isBusy:799 → power:820 → extract:836 → push:868(CarryN + setAssemblerSize) → "
                + "waitingFor:878 → getValue#2:922；每条降级原因只报一次，另每 60 s 一条汇总");
    }

    @Unique private void pe$noticeEnabled(long f) {
        if (!pe$diag() || pe$enabledLogged) return;
        pe$enabledLogged = true;
        PELogger.getLogger().info("[W57-fold] 折叠已启用：f=" + f + "（剩余配方 " + pe$left
                + "），N 经 CarryN 载体读回再 setAssemblerSize 交给机器");
    }

    /** 不是天璇机器的 medium 是常态，只有"本 CPU 根本没有即时档装配线"才值得报一次。 */
    @Unique private void pe$reportMedium(ICraftingMedium medium) {
        if (!pe$need(PE_R_MEDIUM) || pe$instantMedium) return;
        pe$reason(PE_R_MEDIUM, "折叠未启用 b：medium " + medium.getClass().getName()
                + " 不是 TileParallelAssembler，且本 CPU 的任务里没有即时档装配线（pe$instantMedium=false）");
    }

    /** 每次交给天璇机器的 push 采一个样本；窗口满 60 s（≈1200 tick）打一条汇总。 */
    @Unique private void pe$sample(long n) {
        if (!pe$diag()) return;
        final long now = System.currentTimeMillis();
        if (pe$diagStart == 0L) pe$diagStart = now;
        pe$diagPushes++;
        pe$diagSum += (double) n;
        if (n < pe$diagMin) pe$diagMin = n;
        if (n > pe$diagMax) pe$diagMax = n;
        if (n > 1L) pe$diagFolds++;
        else pe$diagSingles++;
        if (now - pe$diagStart < PE_FOLD_DIAG_WINDOW_MS) return;
        PELogger.getLogger().info("[W57-fold] 汇总 " + (now - pe$diagStart) + "ms：push " + pe$diagPushes
                + " 次，折叠生效 " + pe$diagFolds + " 次，f==1 " + pe$diagSingles + " 次，f 最小 " + pe$diagMin
                + " / 最大 " + pe$diagMax + " / 平均 " + Math.round(pe$diagSum / (double) pe$diagPushes));
        pe$diagStart = now;
        pe$diagPushes = 0L;
        pe$diagFolds = 0L;
        pe$diagSingles = 0L;
        pe$diagMin = Long.MAX_VALUE;
        pe$diagMax = 0L;
        pe$diagSum = 0.0D;
    }

    // =====================================================================================================
    // W59 · 「合成做完了但任务不释放」的结算诊断（只观测，不改行为）
    //
    // 目标：一次 1000 熔炉的订单就要能判定下面四种的哪一种：
    //   A 产物根本没到 cpu.injectItems（网络路由/优先级/机器没投）
    //   B 到了，但 Objects.equals(finalOutput, what) 为假（身份/NBT/数量不匹配）→ 落到 :435/:465 的 inventory
    //   C 命中了 finalOutput 分支（:416/:445），但递减量不足（CPU 记 f 份、机器只投 1 份这类系统性缺口）
    //   D waitingFor 里没有该产物（:878 的欠条没记上或被改坏）→ 网络根本不把产物交给合成 CPU
    //
    // 全部是 @Inject(HEAD/RETURN)：没有 @Redirect，没有字段被写回，AE2 的行为逐字节不变。
    // 开关：-Dprojecte.settleDiag=false（默认开），与 W57 的 foldDiag 相互独立。
    //
    // 观测点（未注明时行号 = 695 appeng/me/cluster/implementations/CraftingCPUCluster.java）：
    //   injectItems HEAD/RETURN   :358-473   到达 CPU 的每批产物命中哪条分支、finalOutput 实际减了多少
    //   canAccept RETURN          :348-356   网络有没有把该产物交上来求收、CPU 收不收（拒绝=产物掉进仓储）
    //   completeJob HEAD          :519       每次 completeJob 的现场，与调用来源（:426 / :456 / :738）
    //   submitJob HEAD/RETURN     :1007-1021 新单进来时旧 finalOutput 的下场（合并 :1161 / 覆盖 :1048）
    //   resetFinalOutput HEAD     :227-231   终端 pin 清理（唯一调用方 695 container/implementations/
    //                                        ContainerMEMonitorable.java:508）有没有把旧任务抹掉
    //   cancel HEAD               :641-668   finalOutput 的另一个运行期写点（:668），闭合"旧任务凭空消失"的三种可能
    //   updateCraftingLogic HEAD  :143 调用方  每 tick 刷新聚合行、每 60 s 一条汇总（该 CPU 每个 grid tick 必被
    //                                        调用一次，695 me/cache/CraftingGridCache.java:141-144）
    //
    // 为什么这些点足以把 A 与 D 分开：695 me/storage/NetworkInventoryHandler.java:117-119 与 :140-142 在把物品写进
    // 某个 IMEInventory 之前先问 canAccept；CraftingGridCache.canAccept（:383-391）只认"有 CPU 认领"，而
    // CraftingGridCache.injectItems（:409-415）拿到货后是无条件地对每个 CPU 调 injectItems。于是：
    //   canAccept 被问到 + 结果 false               → 网络有货、没有 CPU 认领（D：产物进仓储）
    //   canAccept 被问到 + 之后出现 injectItems 到达 → 货确实进了 CPU 入口（再看 B/C）
    //   两者都没有，而 finalOutput 还剩 > 0         → 货根本没进网络（A）
    // =====================================================================================================

    @Shadow private IAEItemStack finalOutput;
    @Shadow private IItemList<IAEItemStack> waitingFor;
    @Shadow private IItemList<IAEItemStack> waitingForMissing;
    @Shadow private ICraftingLink myLastLink;

    /** 诊断开关（-Dprojecte.settleDiag=false 关闭）。 */
    @Unique private boolean pe$settleSet;
    @Unique private boolean pe$settleOn;

    @Unique private boolean pe$settle() {
        if (!pe$settleSet) {
            pe$settleSet = true;
            pe$settleOn = !"false".equalsIgnoreCase(System.getProperty("projecte.settleDiag", "true"));
        }
        return pe$settleOn;
    }

    /** 汇总窗口：60 s，与 W57 的窗口同量级，两份日志便于按时间对齐。 */
    private static final long PE_SETTLE_WINDOW_MS = 60_000L;
    /** 聚合行的六列：次数 / 投入总量 / finalOutput 减少量 / 欠条核销量 / 末次 finalOutput 剩余 / 末次欠条剩余。 */
    private static final int PE_A_CALLS = 0;
    private static final int PE_A_WHAT = 1;
    private static final int PE_A_FIN = 2;
    private static final int PE_A_DEBT = 3;
    private static final int PE_A_FINLAST = 4;
    private static final int PE_A_ISLAST = 5;

    /** 本 tick 的合并桶：键 = 身份|分支|结论，值见 PE_A_*；每 tick 打一次再清空，同一身份因此每 tick 至多一行。 */
    @Unique private Map<String, long[]> pe$agg = new HashMap<>();
    @Unique private boolean pe$settleBooted;
    /** 窗口起点与窗口内计数（全部来自实际读到的字段/参数，不做推断）。 */
    @Unique private long pe$wStart;
    @Unique private long pe$wInject;
    @Unique private long pe$wFin;
    @Unique private long pe$wInv;
    @Unique private long pe$wNone;
    @Unique private long pe$wSim;
    @Unique private long pe$wOffer;
    @Unique private long pe$wRefuse;
    @Unique private long pe$wComplete;
    @Unique private long pe$wFinDelta;
    /** injectItems 的前像：HEAD 存、RETURN 读后像算差值；pe$injOpen 为假说明这次不该打。 */
    @Unique private boolean pe$injOpen;
    @Unique private String pe$injId = "";
    @Unique private String pe$injBranch = "";
    @Unique private long pe$injWhat;
    @Unique private long pe$injIsBefore;
    @Unique private long pe$injFinBefore;
    /** submitJob 的前像：旧 finalOutput 的身份与数量，用来判定新单是"合并"还是"覆盖"。 */
    @Unique private String pe$subOldId = "null";
    @Unique private long pe$subOldSize;
    @Unique private boolean pe$subHadFin;

    /** 物品身份串 id#damage/nbt:<hex>。NBT 只打内容 hash（1.7.10 的 NBTTagCompound 覆写了 hashCode，:460），
     *  够把两行日志并排比较，又不把整份 NBT 写进日志。 */
    @Unique private static String pe$id(IAEItemStack stack) {
        if (stack == null) return "null";
        final ItemStack is = stack.getItemStack();
        if (is == null || is.getItem() == null) return "empty";
        final NBTTagCompound tag = is.getTagCompound();
        return is.getItem().getUnlocalizedName() + "#" + is.getItemDamage()
                + (tag == null ? "/-" : "/nbt:" + Integer.toHexString(tag.hashCode()));
    }

    /** 同物品（忽略数量、**忽略 NBT**）：B（身份/NBT 不匹配）必须仍被这个过滤器放进来，否则看不见它。 */
    @Unique private static boolean pe$sameItem(IAEItemStack a, IAEItemStack b) {
        return a != null && b != null && a.getItem() == b.getItem() && a.getItemDamage() == b.getItemDamage();
    }

    /** waitingFor / waitingForMissing 的规模快照。其中 0 = 已经核销到 0 却还留在表里的僵尸条目：它们让 :1015 与
     *  isBusy():1202 永远为真，而 :350-356 的 canAccept 又认不出它们。 */
    @Unique private String pe$waitingText() {
        long n = 0L, total = 0L, zero = 0L;
        for (IAEItemStack s : this.waitingFor) {
            n++;
            total += s.getStackSize();
            if (s.getStackSize() <= 0L) zero++;
        }
        long mn = 0L, mt = 0L;
        for (IAEItemStack s : this.waitingForMissing) {
            mn++;
            mt += s.getStackSize();
        }
        return n + "条/共" + total + "/其中0=" + zero + (mn > 0L ? "；missing " + mn + "条/共" + mt : "");
    }

    /** 记一次注入进本 tick 的合并桶（只累加，不打日志）。 */
    @Unique private void pe$acc(String key, long what, long finDelta, long debtDelta, long finAfter, long isAfter) {
        long[] v = this.pe$agg.get(key);
        if (v == null) {
            v = new long[6];
            this.pe$agg.put(key, v);
        }
        v[PE_A_CALLS]++;
        v[PE_A_WHAT] += what;
        v[PE_A_FIN] += finDelta;
        v[PE_A_DEBT] += debtDelta;
        v[PE_A_FINLAST] = finAfter;
        v[PE_A_ISLAST] = isAfter;
    }

    /** 把上一 tick 合并好的行全部打出来并清空。 */
    @Unique private void pe$flush() {
        if (this.pe$agg.isEmpty()) return;
        for (Map.Entry<String, long[]> e : this.pe$agg.entrySet()) {
            final long[] v = e.getValue();
            PELogger.getLogger().info("[PE-SETTLE] " + e.getKey() + " | 本 tick " + v[PE_A_CALLS] + " 次，投入 x"
                    + v[PE_A_WHAT] + "，finalOutput 减 x" + v[PE_A_FIN] + "（末次剩余 x" + v[PE_A_FINLAST] + "），欠条核销 x"
                    + v[PE_A_DEBT] + "（末次剩余 x" + v[PE_A_ISLAST] + "）");
        }
        this.pe$agg.clear();
    }

    /** 这次注入会走 :399-473 的哪一条分支——由 HEAD 处实际读到的字段/参数决定，不是猜：type 决定 SIMULATE 分支
     *  (:367)，欠条有无决定 :400，欠条与投入的大小关系决定 :404 还是 :438，Objects.equals(finalOutput, …) 决定
     *  走 finalOutput 分支还是落到 inventory。 */
    @Unique private String pe$branchOf(Actionable type, IAEItemStack what, IAEItemStack debt, boolean equalsFin) {
        if (type != Actionable.MODULATE) return "SIMULATE(:367-398)";
        if (debt == null || debt.getStackSize() <= 0L) return "无欠条(:473 原样退回)";
        if (debt.getStackSize() >= what.getStackSize()) {
            return equalsFin ? "finalOutput(:416-431)" : "欠条→inventory(:435)";
        }
        final IAEItemStack insert = what.copy();
        insert.setStackSize(debt.getStackSize());
        return Objects.equals(this.finalOutput, insert) ? "finalOutput(:445-462)" : "欠条→inventory(:465)";
    }

    /**
     * :358 {@code injectItems} 的入口。只记前像：物品身份、投入量、欠条剩余、finalOutput 剩余、Objects.equals 的结果、
     * 以及据此确定的分支。真正的"减了多少"在 RETURN 用后像算（:419/:448 两处 decStackSize 都在方法体内）。
     */
    @Inject(method = "injectItems(Lappeng/api/storage/data/IAEStack;Lappeng/api/config/Actionable;Lappeng/api/networking/security/BaseActionSource;)Lappeng/api/storage/data/IAEStack;", at = @At("HEAD"))
    private void pe$settleInjectHead(IAEStack input, Actionable type, BaseActionSource src,
            CallbackInfoReturnable<IAEStack> cir) {
        if (!pe$settle()) return;
        this.pe$injOpen = false;
        if (!(input instanceof IAEItemStack)) return;
        final IAEItemStack what = (IAEItemStack) input;
        if (!pe$sameItem(what, this.finalOutput)) return;
        final IAEItemStack debt = this.waitingFor.findPrecise(what);
        final boolean equalsFin = Objects.equals(this.finalOutput, what);
        this.pe$injOpen = true;
        this.pe$injId = pe$id(what);
        this.pe$injWhat = what.getStackSize();
        this.pe$injIsBefore = debt == null ? 0L : debt.getStackSize();
        this.pe$injFinBefore = this.finalOutput.getStackSize();
        this.pe$injBranch = pe$branchOf(type, what, debt, equalsFin);
    }

    /**
     * :358 {@code injectItems} 的出口。用前像/后像的差判定这一次到底发生了什么：
     *   finalOutput 减了 → 命中 :416 或 :445，且减的量就是 C 要看的那个数；
     *   只核销了欠条、finalOutput 没动 → 命中 :435/:465，也就是 B（身份/NBT 不匹配，产物进了 CPU 的 inventory）；
     *   两者都没动 → 落到 :473 原样退回，欠条里没有它，也就是 D。
     */
    @Inject(method = "injectItems(Lappeng/api/storage/data/IAEStack;Lappeng/api/config/Actionable;Lappeng/api/networking/security/BaseActionSource;)Lappeng/api/storage/data/IAEStack;", at = @At("RETURN"))
    private void pe$settleInjectReturn(IAEStack input, Actionable type, BaseActionSource src,
            CallbackInfoReturnable<IAEStack> cir) {
        if (!pe$settle() || !this.pe$injOpen) return;
        this.pe$injOpen = false;
        if (!(input instanceof IAEItemStack)) return;
        final IAEItemStack what = (IAEItemStack) input;
        final IAEItemStack debt = this.waitingFor.findPrecise(what);
        final long isAfter = debt == null ? 0L : debt.getStackSize();
        final long finAfter = this.finalOutput == null ? -1L : this.finalOutput.getStackSize();
        final long finDelta = this.finalOutput == null ? 0L : Math.max(0L, this.pe$injFinBefore - finAfter);
        final long debtDelta = Math.max(0L, this.pe$injIsBefore - isAfter);
        if (type != Actionable.MODULATE) {
            this.pe$wSim++;
            return;
        }
        this.pe$wInject++;
        this.pe$wFinDelta += finDelta;
        String verdict;
        if (finDelta > 0L) {
            verdict = "finalOutput 命中";
            this.pe$wFin++;
        } else if (debtDelta > 0L) {
            verdict = "欠条核销但 finalOutput 未动(→inventory)";
            this.pe$wInv++;
        } else {
            verdict = "无欠条可用(原样退回)";
            this.pe$wNone++;
        }
        pe$acc(this.pe$injId + " x" + this.pe$injWhat + " | " + this.pe$injBranch + " | " + verdict,
                this.pe$injWhat, finDelta, debtDelta, finAfter, isAfter);
    }

    /**
     * :348 {@code canAccept} 的返回处。网络在把物品写进这个 cache 之前先问它
     * （695 me/storage/NetworkInventoryHandler.java:117-119、:140-142）。这里只看"与 finalOutput 同物品"的那次询问：
     * 被问到并且拒收，说明网络手里有货但没有任何 CPU 认领（产物会进普通仓储）；一次都没被问到，说明货根本没进网络。
     */
    @Inject(method = "canAccept(Lappeng/api/storage/data/IAEStack;)Z", at = @At("RETURN"))
    private void pe$settleCanAccept(IAEStack input, CallbackInfoReturnable<Boolean> cir) {
        if (!pe$settle()) return;
        if (!(input instanceof IAEItemStack)) return;
        final IAEItemStack what = (IAEItemStack) input;
        if (!pe$sameItem(what, this.finalOutput)) return;
        if (Boolean.TRUE.equals(cir.getReturnValue())) {
            this.pe$wOffer++;
            return;
        }
        this.pe$wRefuse++;
        // 每个窗口只在第一次拒收时打一条：这条是 D（欠条没记上）最直接的证据——网络手里确实有这批产物，
        // 是 CPU 自己说不要，于是它会按 :140-152 的路由落到别的（普通仓储）里去。
        if (this.pe$wRefuse == 1L) {
            PELogger.getLogger().info("[PE-SETTLE] 路由拒收：网络把 " + pe$id(what) + " x" + what.getStackSize()
                    + " 交上来求收，本 CPU canAccept=false（waitingFor 里没有这张欠条）| finalOutput="
                    + pe$id(this.finalOutput) + " 剩余 x"
                    + (this.finalOutput == null ? "-" : this.finalOutput.getStackSize()) + " | waitingFor="
                    + pe$waitingText());
        }
    }

    /**
     * :519 {@code completeJob} 的入口。AE2 只有三个调用点：:426（:404 整批命中）、:456（:438 部分命中）、
     * :738（:729 fake-crafting）。injectItems 里进来的两次，来源就是 HEAD 记下的那条分支；其余情况是 :738。
     *
     * <p>现场数字全部是实读：tasks 条数（:520 的 {@code if (this.hasRemainingTasks()) return;} 是"任务没释放"最直接的
     * 一处早退，任何 >0 都会让它直接返回）、waitingFor 的条数与总量。这里**不调用** isBusy()/hasRemainingTasks()：
     * 那两个方法会 removeIf 掉 value<=0 的表项（:1195-1197），等于替 AE2 做了一次清理——诊断不许改状态。
     */
    @Inject(method = "completeJob()V", at = @At("HEAD"))
    private void pe$settleComplete(CallbackInfo ci) {
        if (!pe$settle()) return;
        this.pe$wComplete++;
        final String site = this.pe$injOpen ? this.pe$injBranch : "updateCraftingLogic:729-741(fake-crafting)";
        PELogger.getLogger().info("[PE-SETTLE] completeJob() ← " + site + " | finalOutput=" + pe$id(this.finalOutput)
                + " 剩余 x" + (this.finalOutput == null ? "-" : this.finalOutput.getStackSize()) + " | tasks="
                + tasks.size() + (tasks.isEmpty() ? "" : "（:520 会先问 hasRemainingTasks，>0 即早退）")
                + " | waitingFor=" + pe$waitingText() + " | myLastLink=" + (this.myLastLink == null ? "null" : "有"));
    }

    /**
     * :1007 {@code submitJob} 的入口：先把旧 finalOutput 的原值记下来（:1048 会把它整个换掉，:1161 则是在它上面
     * 累加），这样 RETURN 就能说出"旧任务是被合并了、被覆盖了，还是本来就是结算完的陈值"。
     */
    @Inject(method = "submitJob(Lappeng/api/networking/IGrid;Lappeng/api/networking/crafting/ICraftingJob;Lappeng/api/networking/security/BaseActionSource;Lappeng/api/networking/crafting/ICraftingRequester;)Lappeng/api/networking/crafting/ICraftingLink;", at = @At("HEAD"))
    private void pe$settleSubmitHead(IGrid grid, ICraftingJob job, BaseActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingLink> cir) {
        if (!pe$settle()) return;
        this.pe$subHadFin = this.finalOutput != null;
        this.pe$subOldId = pe$id(this.finalOutput);
        this.pe$subOldSize = this.finalOutput == null ? 0L : this.finalOutput.getStackSize();
        if (!this.pe$subHadFin) return;
        final IAEItemStack out = job == null ? null : job.getOutput();
        PELogger.getLogger().info("[PE-SETTLE] submitJob 进来：旧 finalOutput=" + this.pe$subOldId + " x"
                + this.pe$subOldSize + " | tasks=" + tasks.size() + " | waitingFor=" + pe$waitingText()
                + " | 新订单=" + pe$id(out) + " x" + (out == null ? "-" : String.valueOf(out.getStackSize()))
                + " | :1009-1011 前两项（不清理版）="
                + (this.myLastLink != null && (tasks.size() > 0 || !this.waitingFor.isEmpty()) && out != null
                        && this.finalOutput != null && this.finalOutput.isSameType(out)));
    }

    /** :1007 {@code submitJob} 的出口：判定这次提交把旧 finalOutput 怎么了。 */
    @Inject(method = "submitJob(Lappeng/api/networking/IGrid;Lappeng/api/networking/crafting/ICraftingJob;Lappeng/api/networking/security/BaseActionSource;Lappeng/api/networking/crafting/ICraftingRequester;)Lappeng/api/networking/crafting/ICraftingLink;", at = @At("RETURN"))
    private void pe$settleSubmitReturn(IGrid grid, ICraftingJob job, BaseActionSource src,
            ICraftingRequester requester, CallbackInfoReturnable<ICraftingLink> cir) {
        if (!pe$settle()) return;
        final ICraftingLink link = cir.getReturnValue();
        final IAEItemStack out = job == null ? null : job.getOutput();
        final long nowSize = this.finalOutput == null ? -1L : this.finalOutput.getStackSize();
        final String nowId = pe$id(this.finalOutput);
        final long outSize = out == null ? 0L : out.getStackSize();
        String how;
        if (link == null) {
            how = "未提交（返回 null，旧值未动）";
        } else if (out != null && nowSize > this.pe$subOldSize && nowSize == this.pe$subOldSize + outSize
                && nowId.equals(this.pe$subOldId)) {
            how = "合并 mergeJob(:1161 finalOutput.add)";
        } else if (out != null && nowSize == outSize) {
            how = "替换 :1048 finalOutput = job.getOutput()";
        } else {
            how = "其它（两侧数值见本行）";
        }
        PELogger.getLogger().info("[PE-SETTLE] submitJob 出去：" + how + " | 旧=" + this.pe$subOldId + " x"
                + this.pe$subOldSize + " → 现=" + nowId + " x" + nowSize + " | 新订单=" + pe$id(out) + " x"
                + (out == null ? "-" : String.valueOf(outSize)) + " | link="
                + (link == null ? "null" : link.getCraftingID()) + " | tasks=" + tasks.size() + " | waitingFor="
                + pe$waitingText());
    }

    /** :227 {@code resetFinalOutput}：唯一调用方是终端的 pin 清理（695 ContainerMEMonitorable.java:501-513），
     *  用来排除"旧任务其实是被终端抹掉的"这条。 */
    @Inject(method = "resetFinalOutput()V", at = @At("HEAD"))
    private void pe$settleReset(CallbackInfo ci) {
        if (!pe$settle()) return;
        PELogger.getLogger().info("[PE-SETTLE] resetFinalOutput(): 被清掉的 finalOutput=" + pe$id(this.finalOutput)
                + " x" + (this.finalOutput == null ? "-" : this.finalOutput.getStackSize()) + " | 调用方="
                + pe$caller());
    }

    /** :641 {@code cancel()}：这是 finalOutput 的第二个运行期写点（:668）。加这一条是为了把"旧任务凭空消失"
     *  的三个可能写点（:229 终端清理、:668 取消、:1048 新单）在日志里全部闭合。 */
    @Inject(method = "cancel()V", at = @At("HEAD"))
    private void pe$settleCancel(CallbackInfo ci) {
        if (!pe$settle()) return;
        PELogger.getLogger().info("[PE-SETTLE] cancel(): 被清掉的 finalOutput=" + pe$id(this.finalOutput)
                + " x" + (this.finalOutput == null ? "-" : this.finalOutput.getStackSize()) + " | tasks="
                + tasks.size() + " | waitingFor=" + pe$waitingText() + " | 调用方=" + pe$caller());
    }

    /** 第一个不在本 mixin / 不在目标类里的栈帧，用来指认 resetFinalOutput 的调用方。 */
    @Unique private static String pe$caller() {
        final StackTraceElement[] st = new Throwable().getStackTrace();
        for (StackTraceElement e : st) {
            final String c = e.getClassName() == null ? "" : e.getClassName();
            if (c.startsWith("moze_intel.projecte.mixins")) continue;
            if (c.endsWith("CraftingCPUCluster")) continue;
            return c + "." + e.getMethodName() + ":" + e.getLineNumber();
        }
        return "?";
    }

    /**
     * 每个 grid tick 一次的刷新点（695 me/cache/CraftingGridCache.java:141-144 对每个 CPU 无条件下调一次
     * {@code updateCraftingLogic}，与这台 CPU 忙不忙无关）。做两件事：把上一 tick 合并好的行打出来；每 60 s 一条汇总。
     */
    @Inject(method = "updateCraftingLogic(Lappeng/api/networking/IGrid;Lappeng/api/networking/energy/IEnergyGrid;Lappeng/me/cache/CraftingGridCache;)V", at = @At("HEAD"))
    private void pe$settleTick(IGrid grid, appeng.api.networking.energy.IEnergyGrid energy, CraftingGridCache cache,
            CallbackInfo ci) {
        if (!pe$settle()) return;
        if (!this.pe$settleBooted) {
            this.pe$settleBooted = true;
            PELogger.getLogger().info("[PE-SETTLE] 结算诊断开启（-Dprojecte.settleDiag=false 关闭）。打点："
                    + "injectItems HEAD/RETURN:358-473、canAccept RETURN:348-356、completeJob HEAD:519、"
                    + "submitJob HEAD/RETURN:1007、resetFinalOutput HEAD:227、cancel HEAD:641、updateCraftingLogic HEAD(汇总)。"
                    + "同一身份每 tick 至多一行，另每 60 s 一条汇总");
        }
        pe$flush();
        final long now = System.currentTimeMillis();
        if (this.pe$wStart == 0L) {
            this.pe$wStart = now;
            return;
        }
        if (now - this.pe$wStart < PE_SETTLE_WINDOW_MS) return;
        PELogger.getLogger().info("[PE-SETTLE] 汇总 " + (now - this.pe$wStart) + "ms：finalOutput="
                + pe$id(this.finalOutput) + " 剩余 x" + (this.finalOutput == null ? "-" : this.finalOutput.getStackSize())
                + " | 到达 " + this.pe$wInject + " 次（命中 finalOutput " + this.pe$wFin + " 次/共减 x"
                + this.pe$wFinDelta + "；只核销欠条 " + this.pe$wInv + " 次；无欠条 " + this.pe$wNone + " 次；SIMULATE "
                + this.pe$wSim + " 次）| 路由询问：接受 " + this.pe$wOffer + " / 拒绝 " + this.pe$wRefuse
                + " | completeJob " + this.pe$wComplete + " 次 | tasks=" + tasks.size() + " | waitingFor="
                + pe$waitingText() + (this.pe$root != null ? " | lane " + (this.pe$lane + 1) : ""));
        this.pe$wStart = now;
        this.pe$wInject = 0L;
        this.pe$wFin = 0L;
        this.pe$wInv = 0L;
        this.pe$wNone = 0L;
        this.pe$wSim = 0L;
        this.pe$wOffer = 0L;
        this.pe$wRefuse = 0L;
        this.pe$wComplete = 0L;
        this.pe$wFinDelta = 0L;
    }
}
