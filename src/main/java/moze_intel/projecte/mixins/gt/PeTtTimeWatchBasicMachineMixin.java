package moze_intel.projecte.mixins.ae2;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPaymentContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 单方块机器的怀表接口：**扣电拦截**（规格 12.1/12.3/14.4）+ **进度注入（普通）/ 循环重入（极限）**（规格 C4/15.1）。
 *
 * <p><b>扣电拦截点。</b>{@code MTEBasicMachine.drainEnergyForProcess(long)}（{@code :687-689}）是单方块唯一的
 * 扣电口，调用点只有一个（{@code :549}，机器自己的 {@code onPostTick}）。拦住它，一台机器这一 tick 的电就换成
 * 怀表付。</p>
 *
 * <p><b>这一处没有 cosmic 让位判定，是有意的。</b>恒宇能源仓是<b>多方块</b>的仓角色（{@code HatchRole.COSMIC_ENERGY}
 * 由 {@code PeBigParallel.moduleHost(MTEMultiBlockBase, ...)} 查找），单方块机器不是多方块，物理上挂不了那个仓，
 * 所以这里不存在「与既有 cosmic 付款抢同一笔」的可能；另外三处 {@code drainEnergyInput} 各自带 cosmic 判定。</p>
 *
 * <p><b>蒸汽还是 EU。</b>按 {@code MetaTileEntity.isSteampowered()} 二选一：蒸汽机器扣怀表的蒸汽罐
 * （{@code aEU * 2} mB，2 mB = 1 点内部蒸汽值，来源 {@code MetaTileEntity#fill} 的 {@code aFluid.amount / 2}），
 * 其余扣 EU 额度。两套货币互不换算（规格 14.9）。</p>
 *
 * <p><b>为什么本类还实现 {@link TimeWatchPaymentContext.Accelerable}。</b>mixin 声明的接口会被加到目标类上，
 * 于是 {@code MTEBasicMachine} 的实例运行期就是 {@code Accelerable}，怀表的加速器用 {@code instanceof} 认它并调用
 * {@code timewatch$advance}。进度注入只碰 {@code mProgresstime}，完成判定仍然由机器自己的
 * {@code ++mProgresstime >= mMaxProgresstime}（{@code :550}）负责——我们不伪造完成路径。</p>
 */
@Mixin(value = MTEBasicMachine.class, remap = false)
public abstract class PeTtTimeWatchBasicMachineMixin implements TimeWatchPaymentContext.Accelerable {

    /** 单方块的扣电口（{@code :687}，protected）。 */
    @Shadow
    protected abstract boolean drainEnergyForProcess(long aEUt);

    /**
     * 拦截扣电：怀表付款窗口开着时由怀表付，否则原样交给机器自己（规格 12.3）。
     * 付不出来就 {@code setReturnValue(false)}，与正常缺电完全一致，机器自己走停机路径（规格 18.8）。
     */
    @Inject(method = "drainEnergyForProcess(J)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void timewatch$pay(long aEUt, CallbackInfoReturnable<Boolean> result) {
        if (!TimeWatchPaymentContext.isActive()) return;
        final MTEBasicMachine self = (MTEBasicMachine) (Object) this;
        // 0 消耗：与 GT 原逻辑一致（decreaseStoredEnergyUnits(0) 成功），且不占付款轮次
        if (aEUt <= 0L) {
            result.setReturnValue(true);
            return;
        }
        result.setReturnValue(
            TimeWatchPaymentContext.payMachineEnergy(aEUt, TimeWatchPaymentContext.isSteamPowered(self)));
    }

    /**
     * 推进虚拟 tick，三种加速方式（{@link TimeWatchPaymentContext#acceleratesByReentry()} /
     * {@link TimeWatchPaymentContext#jumpsProgressFirst()}），付款都只按 (N-1) 个 tick 计
     * （N = 倍率，N-1 = 这一 tick 额外买的 tick 数）：
     * <ul>
     * <li><b>跳进度</b>（加速方式 = 自动且没开极速，或强制「跳进度」）：把进度一次推
     * {@code min(N-1, 剩余-1)} 格，按同样的格数逐 tick 扣款。一个 server tick
     * 至多完成<b>一条</b>配方（完成分支在 {@code :550}，接下一单要等同函数末尾的 {@code checkRecipe()}），
     * 所以这条语义买到的是「省时间」，不是「一 tick 多单」；</li>
     * <li><b>逐 tick 重入</b>（自动 + 极速，或强制「逐 tick」）：在同一个 server tick 里跑最多 N-1 次<b>真实</b>
     * {@code onPostTick}。每轮都有自己的一次 {@code ++mProgresstime}、自己的完成分支（{@code :550-565}，置
     * {@code tSucceeded = true}）和自己的 {@code checkRecipe()}（{@code :626} 由 {@code tSucceeded} 放行）——
     * 一条配方能在 0.05s 内被完成多次，这才是「一 tick 多单」的入口。只有「自动 + 极速」会先把进度跳到
     * {@code max-1}（{@link TimeWatchPaymentContext#jumpsProgressFirst()}），强制「逐 tick」不跳：
     * 它要的就是每一轮都真的走一遍 GT 的推进逻辑。</li>
     * </ul>
     * <p>
     * 第 1 个 tick 永远由机器自己的 {@code onPostTick} 付（规格第十八节），怀表只买第 2..N 个。机器付不起那
     * 1 个 tick 时钱照扣、进度不动（情况 A，规格 18.6）；怀表付不出时安静地少推几个 tick、不停机
     * （情况 B，规格 18.8）。
     *
     * <p><b>注入路径也吃自适应预算（2026-11-24 反转）。</b>旧口径写的是「GT 加速走进度注入、O(1)、
     * 不吃自适应预算、不随熔断停」（规格 22.7.2 / 验收 84），这条已被推翻：极速 256 倍意味着
     * <b>每 tick 最多 255 次真实 tick 重入</b>（每次含一次 {@code checkRecipe} 全表扫描），
     * 一台 1 tick 配方的机器单独就能把 MSPT 顶穿。所以现在：</p>
     * <ul>
     * <li><b>预算为 0（MSPT 已越过目标值）时一个虚拟 tick 都不推进</b> —— 方法第一句就返回，
     * 连「跳到 max-1」这一步也不做，与方块重放路径的 {@code replayStopped} 同形；</li>
     * <li>极限循环每一轮之前问一次 {@link TimeWatchPaymentContext#budgetExhausted()}，到点就 break。</li>
     * </ul>
     * <p>
     * 超时 break 与「付不出」break 同形：<b>不扣未发生的钱、不停机</b>——预算只管「还准不准再跑一轮」，
     * 已经跑成的那几轮的账在 {@code drainEnergyForProcess} 里就付清了，没跑的轮次根本没发生，
     * 而机器自己的停机路径只在它<b>拿到 false</b> 时触发，我们这里从不把 false 递给机器。
     */
    @Override
    public int timewatch$advance(int virtualTicks) {
        final MTEBasicMachine self = (MTEBasicMachine) (Object) this;
        // 本轮预算已经用完（含 budget == 0 这种「MSPT 已越过目标值」的情形）：这台机器这一 tick
        // 一个虚拟 tick 都不推进，也不跳进度、不代付欠电罚款。与方块重放路径 budget == 0 时
        // 直接 continue 完全同形，是 2026-11-24 反转后的核心语义
        if (TimeWatchPaymentContext.budgetExhausted()) return 0;
        // mMaxProgresstime == 0：没有配方，既不收费也不推进
        if (self.mMaxProgresstime <= 0 || virtualTicks <= 0) return 0;

        final long perTick = self.mEUt;

        // mProgresstime < 0：GT 的欠电停摆态（{@code :572} 置 -100）。机器停着，但钱照扣（情况 A）。
        // 这一条绝不放行重入或跳进度：{@code :549} 的条件是 `mProgresstime < 0 || drainEnergyForProcess(mEUt)`，
        // 负进度会短路跳过扣电，重入/跳进都等于让怀表免费复活一台已经停摆的机器
        if (self.mProgresstime < 0) {
            timewatch$charge(perTick, virtualTicks);
            return 0;
        }

        if (TimeWatchPaymentContext.acceleratesByReentry()) {
            // 跳进免费：一次推到 max-1（不是 = max：下一轮的 ++/>= 触发完成，产出、副产物、溢流全部走
            // 机器原本的完成路径）。这一步不额外扣钱——它买的只是「离完成还差一格」。
            // 注意这里**没有** cap<=0 的早退：进度已经停在 max-1 时，机器这一 tick 本来就该完成，
            // 极限模式下更要用重入把「完成后接下一单」也放进同一个 server tick 里。
            // ★ 只有「自动 + 极速」跳：加速方式 = 逐 tick 时玩家明确要求不跳进度（见 jumpsProgressFirst）
            if (TimeWatchPaymentContext.jumpsProgressFirst()) self.mProgresstime = self.mMaxProgresstime - 1;

            final IGregTechTileEntity base = self.getBaseMetaTileEntity();
            final boolean steam = TimeWatchPaymentContext.isSteamPowered(self);
            int done = 0;

            for (int i = 0; i < virtualTicks; i++) {
                // 上一轮把配方跑完了、checkRecipe 又没接到下一条：这条绑定这一 tick 的活到此为止
                if (self.mMaxProgresstime <= 0) {
                    TimeWatchPaymentContext.extremeProbe("norecipe");
                    break;
                }
                // 本轮预算到点：安静地降速。这一轮还没发生，所以没有钱要付，也没有进度要退
                if (TimeWatchPaymentContext.budgetExhausted()) {
                    TimeWatchPaymentContext.extremeProbe("budget");
                    break;
                }
                // ★ 单价每轮重读一次：跳进之后 checkRecipe 会换掉配方，而单价正是从 mEUt 来的。
                //   在循环外读一次（旧写法）等于拿「跳进前那条配方」的价钱去买「跳进后那条配方」的 tick，
                //   而这两条配方的 mEUt 完全可以不同（实机就是这样：跳进后配方被换掉、mEUt 变 0，
                //   于是 canPayMachineEnergy(0) 之前的旧判断拿的是过期数字，整轮被误判成「付不出」）。
                final long unit = self.mEUt;

                // 情况 B：怀表付不出这一轮 —— 安静地降回 1 倍速。绝不能放它进去：机器自己拿到 false 会走
                // :567-573 的停机路径（stutterProcess，并把进度置 -100），怀表就成了能把机器弄停的东西。
                // ★ unit <= 0 = 免费配方：照跑。与普通模式 timewatch$charge 的口径对齐
                //   （那条路径上 drainEnergyForProcess(aEUt<=0) 直接返回 true），免费配方不该因为单价是 0
                //   就被判成「付不出」——那正是 done=0 最可能的元凶。
                if (unit > 0L && !TimeWatchPaymentContext.canPayMachineEnergy(unit, steam)) {
                    if (TimeWatchPaymentContext.DEBUG_EXTREME)
                        TimeWatchPaymentContext.extremeProbe("canpay unit=" + unit);

                    break;
                }

                // 完整的一 tick：扣电 → ++mProgresstime → 完成产出 → checkRecipe 接下一单，全部由 GT 自己走。
                // 这一轮的钱由 onPostTick 内的 drainEnergyForProcess 经拦截点付，这里绝不能再自己扣一次（双扣）。
                // aTick 传 base.getTimer()（= mTickTimer）而不是 getTimer()+i：这一个 server tick 里 GT 给的
                // 就是这个值，自动输出门（aTick % 20 / % 600）也按它判，冒充未来 tick 会让输出门逻辑失真
                self.onPostTick(base, base.getTimer());
                done++;
            }

            if (TimeWatchPaymentContext.DEBUG_EXTREME)
                TimeWatchPaymentContext.extremeProbe("ran " + done + "/" + virtualTicks);

            return done;
        }

        // 完成还差多少；最后一步留给机器自己的 ++mProgresstime >= mMaxProgresstime，绝不推过头
        final int cap = self.mMaxProgresstime - self.mProgresstime - 1;
        if (cap <= 0) return 0;
        final int want = Math.min(virtualTicks, cap);
        // 第 1 个 tick 必须机器自付：这台机器这一 tick 到底买不买得起（非破坏性判定，不扣它的电）
        final boolean selfPowered = timewatch$selfCanPayOneTick(self);
        final int paid = timewatch$charge(perTick, want);

        // 情况 B：怀表付不出，少推进几个 tick 就完事，机器照常跑它自己的 1 倍速
        if (paid <= 0) return 0;
        // 情况 A：钱已经扣了，进度不动（机器这一 tick 供能不足）
        if (!selfPowered) return 0;

        self.mProgresstime += paid;
        return paid;
    }

    /**
     * 逐 tick 从怀表付款，返回付成功的 tick 数。走的是被拦截的 {@code drainEnergyForProcess}：
     * 上下文开着时拦截点直接扣怀表并返回 true，机身 EU 一分不动。
     * <p>
     * 每一格之前判一次预算：到点就停手，剩下的格子不扣钱（普通路径一次买好几格，所以这一句必须在这里，
     * 不能只在 {@link #timewatch$advance} 开头判）。
     */
    @Unique
    private int timewatch$charge(long perTick, int ticks) {
        int paid = 0;
        for (int i = 0; i < ticks; i++) {
            if (TimeWatchPaymentContext.budgetExhausted()) break;
            if (!drainEnergyForProcess(perTick)) break;
            paid++;
        }
        return paid;
    }

    /**
     * 机器自己这一 tick 买不买得起：只问 {@code BaseMetaTileEntity} 的存量（EU 或蒸汽取大者），不扣电。
     * 真正的付款仍然发生在机器自己的 {@code onPostTick} 里。
     */
    @Unique
    private boolean timewatch$selfCanPayOneTick(MTEBasicMachine self) {
        final IGregTechTileEntity base = self.getBaseMetaTileEntity();
        if (!(base instanceof BaseMetaTileEntity tile)) return false;
        return tile.isUniversalEnergyStored(self.mEUt);
    }
}
