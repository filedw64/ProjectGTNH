package moze_intel.projecte.mixins.ae2;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import moze_intel.projecte.gameObjs.items.timewatch.MeasuredPollAccelerator;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPaymentContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 多方块的怀表接口：**扣电拦截**（{@code MTEMultiBlockBase.drainEnergyInput(long)}，{@code :1511}）+
 * **进度注入（普通）/ 循环重入（极限）**（{@code runMachine}，{@code :727}）。
 *
 * <p><b>为什么循环重入就够。</b>{@code runMachine} 的每一轮都是一次 {@code onRunningTick}，
 * 而 {@code onRunningTick}（{@code :926-938}）在 {@code mEUt < 0} 时正好调一次
 * {@code drainEnergyInput(getActualEnergyUsage())}（{@code :932}）。所以「重入一轮」= 「推进一个虚拟 tick」
 * = 「付一次电」，付费与进度天然 1:1；配方完成、{@code checkRecipe}、产出与污染全部由 GT 自己走
 * （{@code :734-760}）。</p>
 *
 * <p><b>cosmic 让位（规格第十三节，验收 28/29）。</b>注入方法的第一句就是
 * {@code PeBigParallel.moduleHost(machine, HatchRole.COSMIC_ENERGY)} 判定（复用既有入口，不新造），
 * 可达时直接 {@code return} 且**不设置返回值**，让机器自己的实体或既有 cosmic mixin 继续处理。
 * 与那三个 mixin 是<b>条件互斥</b>而不是抢优先级：它们只在 cosmic 可达时付钱，这里只在 cosmic 不可达时付钱，
 * 两个守卫各自成立，同一笔 drain 只会有一方扣款。</p>
 *
 * <p><b>绝不为了怀表把机器停掉（规格 18.8 情况 B）。</b>{@code drainEnergyInput} 返回 false 会被
 * {@code onRunningTick} 当成缺电并 {@code stopMachine(POWER_LOSS)}，所以循环在重入<b>之前</b>先用
 * {@code canPayMachineEnergy} 预判：付不出就安静地结束循环，连那一轮都不重入。</p>
 *
 * <p><b>配方被清空后还要继续扣款（规格 18.6 情况 A，R3）。</b>多方块缺电时 GT 的
 * {@code stopMachine} 把 {@code mEUt}、{@code mProgresstime}、{@code mMaxProgresstime} 一起清零
 * （{@code :1289-1292}），单价 {@code getActualEnergyUsage()}（{@code :940-942}）随之变成 0，
 * 于是「没有单价可扣」——惩罚在多方块上凭空失效，而单方块因为保留配方（{@code mEUt} 还在、
 * {@code mProgresstime} 只是置 -100）照旧扣。这里把上一条配方的单价记进
 * {@link TimeWatchPaymentContext} 的缓存，配方被清空后按它继续扣，钱照扣、进度不动。
 * 五个停止条件各自落在代码里：</p>
 * <ul>
 * <li>怀表额度/蒸汽付不出 —— {@code timewatch$chargeStopped} 的付款循环 break（情况 B，安静降速）；</li>
 * <li>本轮自适应预算到点 —— 注入循环每轮之前的 {@code budgetExhausted()} break（2026-11-24 反转后
 * 注入路径也吃软刹车；这一条不停机、不扣未发生的钱）；</li>
 * <li>绑定被移除 —— 加速根本不会被调用（{@code TimeWatch#accelerateTargets} 只遍历现存绑定），
 * 并且那一 tick 结束时由它清掉缓存；</li>
 * <li>tile 失效 —— {@link #timewatch$advance} 开头的 {@code isInvalid()} 分支清缓存并返回；</li>
 * <li>cosmic 可达 —— 同一个开头的 cosmic 判定，把付款让回恒宇能源仓并清缓存；</li>
 * <li>机器重新拿到配方 —— 走正常路径，{@code rememberUnitPrice} 用新单价覆盖旧值。</li>
 * </ul>
 *
 * <p><b>为什么还要一句 {@code paysThroughIntercept}。</b>重入 {@code runMachine} 时机器调的是
 * <b>它自己那份</b>{@code drainEnergyInput}。那份被怀表拦到时付款由怀表付；拦不到时（聚变堆
 * {@code MTEFusionComputer.drainEnergyInput} 恒 {@code return false}）GT 会把这当成真的缺电并停机——
 * 怀表不能有这个能力，所以这类机器一律不加速。原来替聚变堆兜住这条路径的那个 mixin 已按 R1 删除：
 * 它拦的方法本身恒返回 false，真实电账走 {@code mEUStore}，留着只会把第三方 addon 的恒假方法
 * 改成可能返回 true——而它当初唯一的功劳就是让这条重入路径对聚变堆不至于停机，现在由这一句接手。</p>
 */
@Mixin(value = MTEMultiBlockBase.class, remap = false)
public abstract class PeTtTimeWatchMultiBlockMixin implements TimeWatchPaymentContext.Accelerable {

    /** 一轮多方块 tick（{@code :727}，protected）。 */
    @Shadow
    protected abstract void runMachine(gregtech.api.interfaces.tileentity.IGregTechTileEntity aBaseMetaTileEntity,
        long aTick);

    /** 这一 tick 这台机器要多少电（{@code :940}，protected；扩展多方块有自己的覆盖）。 */
    @Shadow
    protected abstract long getActualEnergyUsage();

    /**
     * 拦截扣电：cosmic 可达就让位（不设返回值），否则怀表付款窗口开着时由怀表付（规格 14.4）。
     */
    @Inject(method = "drainEnergyInput(J)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void timewatch$pay(long aEU, CallbackInfoReturnable<Boolean> result) {
        // 第一句：恒宇能源仓可达，不设返回值，让机器自己的实体 / 既有 cosmic mixin 继续处理
        if (TimeWatchPaymentContext.cosmicReachable(this)) return;
        if (!TimeWatchPaymentContext.isActive()) return;
        if (aEU <= 0L) {
            result.setReturnValue(true);
            return;
        }
        result.setReturnValue(
            TimeWatchPaymentContext.payMachineEnergy(aEU, TimeWatchPaymentContext.isSteamPowered(this)));
    }

    /**
     * 推进虚拟 tick，三种加速方式（判定集中在 {@link TimeWatchPaymentContext#acceleratesByReentry()} /
     * {@link TimeWatchPaymentContext#jumpsProgressFirst()}，mixin 只认这两个语义方法）：
     * <b>跳进度</b>按 tick 结算、一次把进度推 {@code min(N-1, 剩余-1)} 格；
     * <b>逐 tick 重入</b>重入 {@code runMachine} 最多 N-1 轮——一轮就是一条配方的最后一次推进
     * 加一次 {@code checkRecipe}，所以同一个 server tick 里能完成多条配方（只有「自动 + 极速」才先把进度
     * 跳到 {@code max-1}，强制「逐 tick」不跳）。
     * 配方已被 GT 清空时按缓存单价继续扣款而不推进。
     * <p>
     * <b>注入路径也吃自适应预算（2026-11-24 反转）。</b>旧口径「GT 加速走进度注入、O(1)、不吃自适应预算、
     * 不随熔断停」（规格 22.7.2 / 验收 84）已推翻：极速 256 倍 = 每 tick 最多 255 次 {@code runMachine}
     * 重入，每轮含一次 {@code checkRecipe} 全表扫描，一台 1 tick 配方的机器就能单独顶穿 MSPT。现在是：
     * 预算为 0（MSPT 越过目标值）时方法第一句就返回、一步都不推进；极限循环每轮之前问一次
     * {@link TimeWatchPaymentContext#budgetExhausted()}，到点 break。
     * 超时 break 与「付不出」break 同形：不扣未发生的钱、不停机（机器只在拿到 {@code drainEnergyInput}
     * 返回 false 时才 {@code stopMachine}，我们从不把 false 递进去）。
     */
    @Override
    public int timewatch$advance(int virtualTicks) {
        final MTEMultiBlockBase self = (MTEMultiBlockBase) (Object) this;
        // 本轮预算已经用完（含 budget == 0 的「MSPT 已越过目标值」）：一步都不推进，
        // 也不进 timewatch$chargeStopped 去代付欠电罚款。这正是方块重放路径 budget == 0 的形态
        if (TimeWatchPaymentContext.budgetExhausted()) return 0;
        if (virtualTicks <= 0) return 0;

        // 停止条件 3：tile 已失效（机器被拆、区块换过对象）——不扣款，顺手把缓存单价丢掉
        final IGregTechTileEntity base = self.getBaseMetaTileEntity();
        if (!(base instanceof BaseMetaTileEntity tile) || tile.isInvalid()) {
            TimeWatchPaymentContext.forgetUnitPrice(self);
            return 0;
        }
        // 停止条件 4：恒宇能源仓可达 —— 付款方是它，怀表让位（连缓存一起丢，免得仓拆了之后拿旧价先扣一笔）
        if (TimeWatchPaymentContext.cosmicReachable(self)) {
            TimeWatchPaymentContext.forgetUnitPrice(self);
            return 0;
        }
        // 扣电口拦不到的机器不加速：重入 runMachine 会让它自己那份 drainEnergyInput 判缺电并停机
        if (!TimeWatchPaymentContext.paysThroughIntercept(self)) {
            TimeWatchPaymentContext.forgetUnitPrice(self);
            return 0;
        }

        final boolean steam = TimeWatchPaymentContext.isSteamPowered(self);

        // 配方已被清空 / 机器停摆：单价算不出来了，按缓存继续扣（规格 18.6 情况 A）
        if (self.mMaxProgresstime <= 0 || self.mProgresstime < 0) {
            return timewatch$chargeStopped(self, tile, virtualTicks, steam);
        }

        if (TimeWatchPaymentContext.acceleratesByReentry()) {
            // 跳进免费：先把当次推到 max-1（下一轮 runMachine 的 ++/>= 完成它，产出、副产物、效率全部走
            // GT 原本的完成路径）。这一步不额外扣钱——它买的只是「离完成还差一格」。
            // ★ 只有「自动 + 极速」跳；加速方式 = 逐 tick 时不跳（见 jumpsProgressFirst 的注释）
            if (TimeWatchPaymentContext.jumpsProgressFirst()) self.mProgresstime = self.mMaxProgresstime - 1;

            int done = 0;
            for (int i = 0; i < virtualTicks; i++) {
                // 上一轮把配方跑完了、checkRecipe 又没接到下一条：这条绑定这一 tick 的活到此为止
                if (self.mMaxProgresstime <= 0 || self.mProgresstime < 0) {
                    TimeWatchPaymentContext.extremeProbe("norecipe");
                    break;
                }
                // 本轮预算到点：安静地降速。这一轮还没重入，所以既没有钱要付，也没有进度要退
                if (TimeWatchPaymentContext.budgetExhausted()) {
                    TimeWatchPaymentContext.extremeProbe("budget");
                    break;
                }
                // 每轮重读单价：跳进之后 checkRecipe 会换掉配方，单价也就跟着换（配方可能是免费的那一条）
                final long usage = getActualEnergyUsage();
                // 不按 tick 从能量仓付费的机器（发电机 mEUt > 0，这里算出来是负数）不加速，否则等于白送速度。
                // ★ 但 usage == 0（免费配方）要照跑：它不需要付钱，与 payMachineEnergy 对 amount <= 0 的
                //   第一句口径一致；把它当「付不出」会静默地让一整类配方在极速下 done=0
                if (usage < 0L) {
                    TimeWatchPaymentContext.extremeProbe("norecipe usage=" + usage);
                    break;
                }
                // 停止条件 5：每一轮都用这一轮的真实单价（配方完成后同一次循环里就可能换成下一条配方）
                TimeWatchPaymentContext.rememberUnitPrice(self, usage);
                // 情况 B：怀表付不起这一轮 —— 安静地降回 1 倍速，绝不触发机器的停机路径
                // （usage <= 0 = 免费配方：直接放行，见上）
                if (usage > 0L && !TimeWatchPaymentContext.canPayMachineEnergy(usage, steam)) {
                    if (TimeWatchPaymentContext.DEBUG_EXTREME)
                        TimeWatchPaymentContext.extremeProbe("canpay usage=" + usage);

                    break;
                }
                // 一轮 = 一次 onRunningTick（:932 里 drainEnergyInput(getActualEnergyUsage()) 付一次电）
                // + ++mProgresstime + 产出 + 重新 checkRecipe。付款由那一轮内部的拦截点完成，
                // 这里绝不能再 extendBudget + 大额 drainEnergyInput（那套会与逐轮付款不一致）
                runMachine(tile, tile.getTimer());
                done++;
            }

            if (TimeWatchPaymentContext.DEBUG_EXTREME)
                TimeWatchPaymentContext.extremeProbe("ran " + done + "/" + virtualTicks);

            return done;
        }

        // 普通：按 tick 结算、只把进度往前推（一个 server tick 至多完成一条配方，买到的是时间）
        final long usage = getActualEnergyUsage();
        // 不按 tick 买电的机器（发电机）不参与加速，否则等于白送速度；usage == 0 是免费配方，照跑
        if (usage < 0L) return 0;
        // 停止条件 5：记下这一条配方的单价，配方被清空后按它继续扣款（timewatch$chargeStopped）
        TimeWatchPaymentContext.rememberUnitPrice(self, usage);

        // 完成还差多少；最后一步留给机器自己的 ++mProgresstime >= mMaxProgresstime，绝不推过头
        final int cap = self.mMaxProgresstime - self.mProgresstime - 1;
        final int want = Math.min(virtualTicks, cap);
        if (want <= 0) return 0;

        int paid = 0;
        for (int i = 0; i < want; i++) {
            // 本轮预算到点：剩下几格不买了（普通路径一次买好几格，所以这一句必须在循环里）
            if (TimeWatchPaymentContext.budgetExhausted()) break;
            // 情况 B：怀表付不起这一轮 —— 安静地少推几格，不停机（付款走同一笔账、同一套蒸汽/EU 货币）
            if (!TimeWatchPaymentContext.payMachineEnergy(usage, steam)) break;
            paid++;
        }
        if (paid <= 0) return 0;

        self.mProgresstime += paid;
        return paid;
    }

    /**
     * 配方已被清空时的继续扣款（R3 / 规格 18.6 情况 A 的多方块版）：钱照扣、进度不动。
     * <p>
     * 只在「缺电停摆」这一种停摆上扣。GT 的 {@code stopMachine} 是清空配方的唯一入口，它一定同时留下
     * {@code wasShutdown() == true}（{@code BaseMetaTileEntity.java:2153-2161}）与
     * {@code getLastShutDownReason() == POWER_LOSS}（{@code :2164-2171}、{@code MTEMultiBlockBase.java:1282-1297}）；
     * 等料空闲、结构不全、污染停机都不带这两条痕迹，所以玩家绑着一台空转等料的机器不会被白扣——
     * 惩罚只对准「机器没电还要跑」。
     * <p>
     * 付款走 {@link TimeWatchPaymentContext#payMachineEnergy}（同一笔账、同一套蒸汽/EU 货币），
     * 一轮一个 tick 的价，共 {@code virtualTicks} 轮；怀表付不出就自然停（情况 B：不停机、不报警）。
     * <p>
     * 这条路径同样吃自适应预算（2026-11-24 反转）：每轮之前判一次截止时刻，到点停手，
     * 剩下的轮次不扣钱——罚的是「没电还要跑」，不是「服务器忙的时候要多付」。
     */
    @Unique
    private int timewatch$chargeStopped(MTEMultiBlockBase self, BaseMetaTileEntity tile, int virtualTicks,
        boolean steam) {
        // 从没在怀表下跑过配方：没有单价，不收钱也不推进
        final long unit = TimeWatchPaymentContext.lastUnitPrice(self);
        if (unit <= 0L) return 0;
        // 停摆原因不是缺电：不扣（空闲等料 / 结构不全 / 污染停机都不该吃玩家的额度）
        if (!tile.wasShutdown() || tile.getLastShutDownReason() != ShutDownReasonRegistry.POWER_LOSS) return 0;

        int charged = 0;
        for (int i = 0; i < virtualTicks; i++) {
            // 本轮预算到点：剩下的轮次不扣（未发生的账不预扣），也不占熔断的时间
            if (TimeWatchPaymentContext.budgetExhausted()) break;
            // 停止条件 1：额度/蒸汽付不出 —— 自然停止（缓存留着，恢复额度后接着按这条单价扣）
            if (!TimeWatchPaymentContext.payMachineEnergy(unit, steam)) break;
            charged++;
        }

        // 这条路径「钱照扣、活没干」，返回值恒为 0，所以预算上报得自己做：
        // 派发点（GTMachineAccelerator.accelerate）只在 done > 0 时上报，看不见这里的付款轮次
        if (charged > 0) MeasuredPollAccelerator.Safety.reportBudgetSpent();

        // 钱照扣、活没干：进度一动不动，和单方块 mProgresstime < 0 那条路径同一个形状
        return 0;
    }

}
