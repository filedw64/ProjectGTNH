package moze_intel.projecte.mixins.ae2;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.common.tileentities.machines.multi.MTEBrickedBlastFurnace;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPaymentContext;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 土高炉（{@code MTEBrickedBlastFurnace}）的怀表接口：**只有进度注入，没有任何扣电分支**。
 *
 * <p><b>为什么它是第四个独立的 mixin，而不是往既有 targets 里再加一个类。</b>这台机器直接继承
 * {@code MetaTileEntity}（{@code MTEBrickedBlastFurnace.java:86}），既不是 {@code MTEBasicMachine} 也不是
 * {@code MTEMultiBlockBase}，与那两处接口注入的宿主既没有共同祖先，也没有它们 {@code @Shadow} 的方法
 * （{@code drainEnergyForProcess}）和字段（{@code mEUt}）。把目标塞进那两个 {@code @Mixin} 的 targets 数组会在
 * 应用期直接失败。所以按 {@code PeTtTimeWatchExtendedMultiBlockMixin} 的先例另起一个类：mixin 声明的接口被加到
 * {@code MTEBrickedBlastFurnace} 上之后，怀表那边的派发
 * （{@code TimeWatch.java:980} 的 {@code mte instanceof TimeWatchPaymentContext.Accelerable}）自己就会认出这台机器，
 * 不需要在加速器里再写一个 instanceof 分支——那一条 instanceof 就是派发点本身。</p>
 *
 * <p><b>为什么不扣 EU / 蒸汽。</b>这台机器没有电账可付：{@code checkRecipe()}（{@code :487}）用
 * {@code isRecipeInputEqual(true, null, inputs)} 一次性按配方扣掉整份煤，时长写在 {@code :497}
 * （{@code mMaxProgresstime = recipe.mDuration}），此后每 tick 只有 {@code ++mProgresstime}（{@code :320}）。
 * 也就是说进度与煤是 1:1 的：一条配方永远只吃一份煤，<b>推进度省不了料</b>，怀表在这台机器上也就没有
 * 一笔可以代为支付的账。凭空给它接一个付款口等于白扣玩家的 EU，所以这一类保持零付款。</p>
 *
 * <p><b>完成路径原样不动。</b>进度只推到 {@code mMaxProgresstime - 1}，下一 tick 由机器自己的
 * {@code ++mProgresstime >= mMaxProgresstime}（{@code :320-329}）触发 {@code addOutputProducts()}、
 * {@code mOutputItems} 清空与状态复位。我们不伪造完成，也绝不越过它。</p>
 */
@Mixin(value = MTEBrickedBlastFurnace.class, remap = false)
public abstract class PeTtTimeWatchBrickedBlastFurnaceMixin implements TimeWatchPaymentContext.Accelerable {

    /**
     * 推进虚拟 tick，返回实际推进的 tick 数（0 表示没推进）。三种加速方式与另外两处同形
     * （判定集中在 {@link TimeWatchPaymentContext#acceleratesByReentry()} /
     * {@link TimeWatchPaymentContext#jumpsProgressFirst()}）：<b>跳进度</b>一次把进度推
     * {@code min(N-1, 剩余-1)} 格；<b>逐 tick 重入</b>先（仅「自动 + 极速」时）跳到 {@code max-1}，
     * 再重入 {@code onPostTick} 最多 N-1 轮，于是同一个 server tick 里能烧完多条配方。
     * <p>
     * 没有付款，所以与另外两处不同，这里不存在「付不出而降速」的分支：能推多少就推多少 ——
     * <b>但自适应预算照样管得住它</b>（2026-11-24 反转，旧口径「注入路径不吃预算」已作废）：
     * 这台机器正是「1 tick 配方」的典型（煤 1:1、{@code mMaxProgresstime = recipe.mDuration}），
     * 极速 256 倍就是每 tick 最多 255 次 {@code onPostTick} 重入，每一轮都含一次 {@code checkRecipe}
     * 全表扫描，不设上限它单独就能顶穿 MSPT。
     * <p>
     * 所以：预算为 0（MSPT 越过目标值）时方法第一句就返回，连「跳到 max-1」都不做；极限循环每轮之前
     * 判一次截止时刻，到点 break。超时 break 与另外两处同形：不扣钱（这台机器本就没有账可扣）、
     * 不停机（{@code mMachine} 与配方都不动，下一 tick 接着跑）。
     */
    @Override
    public int timewatch$advance(int virtualTicks) {
        final MTEBrickedBlastFurnace self = (MTEBrickedBlastFurnace) (Object) this;
        // 本轮预算已经用完（含 budget == 0 的「MSPT 已越过目标值」）：一步都不推进，
        // 也不跳进度。与方块重放路径 budget == 0 时直接 continue 同形
        if (TimeWatchPaymentContext.budgetExhausted()) return 0;
        if (virtualTicks <= 0) return 0;

        // 无配方：空闲时 mMaxProgresstime 就是 0，完成时 :323-324 又把它和进度一起清零
        if (self.mMaxProgresstime <= 0) return 0;
        // 停机态：结构不成形时 onPostTick 的整段推进都关在 :318 的 if (mMachine) 里，进度冻结在原处；
        // 替一台停摆的机器干活就是白送，所以这一条等价于另外两处那条「缺电停摆」的守卫
        if (!self.mMachine) return 0;
        // 负进度这条只与另外两处同形：本类的进度没有负值语义（只有 :320 自增、:204 的 += aProgress、
        // :237 读 NBT 三个写入口），所以它永远不成立；正因如此这里**不能**照抄 mProgresstime <= 0——
        // 刚跑完 checkRecipe 的那一 tick 进度正是 0 而配方已经成立，把 0 当停机态会把正常加速挡掉
        if (self.mProgresstime < 0) return 0;

        if (TimeWatchPaymentContext.acceleratesByReentry()) {
            // 跳进免费（本类没有电账）：一次推到 max-1，下一轮的 ++/>= 完成它，addOutputProducts 照常走。
            // 这里不做 cap<=0 的早退：进度已经停在 max-1 时，极限模式正是要靠重入把「完成 + 接下一单」
            // 压进同一个 server tick。
            // ★ 只有「自动 + 极速」跳；加速方式 = 逐 tick 时不跳（见 jumpsProgressFirst 的注释）
            if (TimeWatchPaymentContext.jumpsProgressFirst()) self.mProgresstime = self.mMaxProgresstime - 1;

            final IGregTechTileEntity base = self.getBaseMetaTileEntity();
            int done = 0;
            for (int i = 0; i < virtualTicks; i++) {
                // 每一轮重新检查：配方在上一轮里完成并被清零（:325-326）、结构散了、进度被写坏，都到此为止
                if (self.mMaxProgresstime <= 0 || !self.mMachine || self.mProgresstime < 0) {
                    TimeWatchPaymentContext.extremeProbe("norecipe");
                    break;
                }
                // 本轮预算到点：安静地降速。这一轮还没发生，所以既没有料要扣，也没有进度要退
                if (TimeWatchPaymentContext.budgetExhausted()) {
                    TimeWatchPaymentContext.extremeProbe("budget");
                    break;
                }
                // 一轮 = 一次完整的一 tick（++mProgresstime → 完成产出 → checkRecipe 接下一单），
                // 煤仍然是 checkRecipe 里 1:1 扣的，跑多快都省不了料
                self.onPostTick(base, base.getTimer());
                done++;
            }

            if (TimeWatchPaymentContext.DEBUG_EXTREME)
                TimeWatchPaymentContext.extremeProbe("ran " + done + "/" + virtualTicks);

            return done;
        }

        // 完成还差多少；最后一步留给机器自己的 ++/>=，绝不推过头
        final int cap = self.mMaxProgresstime - self.mProgresstime - 1;
        if (cap <= 0) return 0;

        final int advance = Math.min(virtualTicks, cap);
        self.mProgresstime += advance;
        return advance;
    }
}
