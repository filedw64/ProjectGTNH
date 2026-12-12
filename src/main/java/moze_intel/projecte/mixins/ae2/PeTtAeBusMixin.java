package moze_intel.projecte.mixins.ae2;

import appeng.api.networking.ticking.TickRateModulation;
import appeng.parts.automation.PartSharedItemBus;
import moze_intel.projecte.gameObjs.items.timewatch.TimeWatchPaymentContext;
import moze_intel.projecte.integration.ae2.AEIntegration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * AE2 输入/输出总线（{@code PartImportBus} / {@code PartExportBus}）的怀表加速口。
 *
 * <p><b>为什么"多调一次 {@code doBusWork()} = 多过一个 tick"。</b>两个总线都实现 {@code IGridTickable}，
 * 但 {@code doBusWork()} 是<b>无状态工作单元</b>：它不读任何 tick 计数器（{@code tickingRequest} 传进来的
 * {@code ticksSinceLastCall} 被直接丢弃，{@code PartImportBus.java:176-178} / {@code PartExportBus.java:294-296}），
 * {@code itemToSend} 每次进入都重新赋值（{@code PartImportBus.java:186}/{@code :193}，
 * {@code PartExportBus.java:101-102}），每笔搬运都重新仿真容器与网络（{@code PartImportBus.java:306-311}）。
 * 所以第 N 次调用的行为和"下一个 tick"完全一致，这也是本类唯一要做的事——见
 * {@code Temp/ae-accel-design.md} §2.A 与 §1.9。
 *
 * <p><b>为什么不碰 AE 的调度账本。</b>本类只在怀表的付款窗口里被调用，发生在 AE 自己那次唤醒
 * <b>之外</b>：{@code TickManagerCache} 的 {@code currentTick}/{@code lastTick}/{@code currentRate}
 * （{@code TickManagerCache.java:65-129}）一个字节都不写，{@code tickingRequest} 的返回值也不改，
 * 而且 {@code doBusWork()} 的调用链上没有任何 {@code wakeDevice/sleepDevice/setRate}
 * （那两个调用只在 {@code PartSharedItemBus.updateState()} 里，由升级槽与红石状态触发，{@code :136-147}）。
 * 这一点同时消掉了设计里那条风险 ③：{@code worked ? FASTER : SLOWER}（{@code PartImportBus.java:243}）
 * 之所以会失真，是因为它在<b>同一个</b> {@code tickingRequest} 里被多次覆盖；我们不进那条路径，
 * 于是 AE 下一次唤醒算出来的速率仍然只反映它自己那一次 {@code doBusWork()}——怀表停手后总线不会更慢。
 *
 * <p><b>付款口径。</b>件数从 AE 自己的扣电点取（{@link AEIntegration#aeBusMeterReset()} 那段窗口，
 * 由 {@code PeTtAeEnergyMeterMixin} 喂数），再乘 {@link #AE_EU_PER_ITEM}。AE 的能量是纯网格货币、
 * 没有 EU 账户可拦（{@code PartSharedItemBus} 不实现 GT 的能量接口），所以怀表这侧只能自己开价；
 * 两者互不重叠（AE 电是网格的，怀表钱是玩家的 EU 额度）。
 *
 * <p><b>MSPT 护栏。</b>每 tick 最多 {@link #AE_MAX_EXTRA_ROUNDS} 个额外轮次，且**任一**轮一件都没搬就立刻
 * 停手：同一 tick 内下一轮看到的是同一份容器与同一份电量，空扫只会重复同一次空扫
 * （设计 §2.A 的"失败模式"：无电时每次调用都搬 0 件却照样花 CPU）。
 */
@Mixin(value = PartSharedItemBus.class, remap = false)
public abstract class PeTtAeBusMixin implements TimeWatchPaymentContext.Accelerable {

    /**
     * <b>怀表货币单价：每搬运 1 件收 64 EU 额度。</b>改价只改这一行。
     * <p>
     * 取 64 的理由：约等于 LV 32 EU/t 跑两个 tick，与"一件物品的搬运值两 tick 的 LV 电"这个量级对齐；
     * 一个满速（4 张加速卡）的输入总线单轮最多 96 件 = 6144 EU，比同档 GT 机器一轮的耗电量高一个量级，
     * 所以它天然比机器加速更贵，不会变成无限吞吐的免费通道。
     * <p>
     * 注意它和 AE 自己的耗电<b>不重叠</b>：AE 按件从网格扣 AE 电（{@code Platform.java:1252}/{@code :1282-1287}），
     * 这里扣的是玩家怀表的 EU 额度（{@code TimeWatchPlayerData}）。
     */
    @Unique
    private static final long AE_EU_PER_ITEM = 64L;

    /**
     * 每 tick 最多额外跑几轮。取 <b>64</b>（而不是 {@code MeasuredPollAccelerator.MAX_MULTIPLIER} 的 256）：
     * 每一轮都含一次容器仿真 + 一次能量仿真（{@code PartImportBus.java:306-311}、
     * {@code PartExportBus.java:349-355}），是纯 CPU 开销；64 轮 × 单轮最多 96 件 = 6144 件/tick
     * ≈ 122,880 件/秒，已经远超任何真实产线，再高只是把 tick 线程烧在大容器的重复扫描上
     * （设计 §5「最大风险 1」）。副作用：极限开关（倍率上限 256）在 AE 总线上实际封顶在 65 倍速。
     */
    @Unique
    private static final int AE_MAX_EXTRA_ROUNDS = 64;

    /** 两个总线各自的 {@code doBusWork()}（子类实现，虚派发）；抽象声明由 Mixin 在应用期校验，缺失即启动失败。 */
    @Shadow
    protected abstract TickRateModulation doBusWork();

    /** 单轮最多搬多少件（加速卡 0/1/2/3/4 张 → 1/8/32/64/96，{@code PartSharedItemBus.java:111-119}）。 */
    @Shadow
    protected abstract int calculateItemsToSend();

    /**
     * 推进 {@code extraRounds} 个额外轮次，返回真正完成并付过钱的轮数。
     * <p>
     * 付款两段式：<b>先按最坏情况预判</b>（{@code calculateItemsToSend() × 单价}，不扣款），付不起就
     * 安静降速（规格里的情况 B，不停机、不搬空单）；<b>跑完再按实际件数结算</b>，所以玩家只为
     * 真正过账的东西付钱。预判用的是上界，实际件数一定 ≤ 它，因此"预判过、结算时却付不出"不会发生。
     */
    @Override
    public int timewatch$advance(int extraRounds) {
        if (extraRounds <= 0 || !TimeWatchPaymentContext.isActive()) return 0;

        final int rounds = Math.min(extraRounds, AE_MAX_EXTRA_ROUNDS);
        int done = 0;

        // 量尺窗口：整个循环只开一次，每轮结算后清零，finally 保证绝不漏给下一个 tick / 下一条绑定。
        // 窗口内只有本类的 doBusWork() 在跑，所以 AE 的每一次 MODULATE 扣电都属于这一轮。
        AEIntegration.aeBusMeterOpen();

        try {
            for (int i = 0; i < rounds; i++) {
                final int perRoundMax = Math.max(1, calculateItemsToSend());

                // 情况 B：额度的上界都不够，就别再跑了（不扣款、不搬空单）
                if (!TimeWatchPaymentContext.canPayMachineEnergy(perRoundMax * AE_EU_PER_ITEM, false)) break;

                doBusWork();

                final long items = AEIntegration.aeBusMeterReset();

                // 一件都没搬：同一 tick 内再调一次只会重复同一次空扫，立刻停（MSPT 护栏的另一半）
                if (items <= 0) break;

                if (!TimeWatchPaymentContext.payMachineEnergy(items * AE_EU_PER_ITEM, false)) break;

                done++;
            }
        } finally {
            AEIntegration.aeBusMeterClose();
        }

        return done;
    }
}
