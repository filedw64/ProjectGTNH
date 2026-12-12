package moze_intel.projecte.integration.gt;

import java.util.HashMap;
import java.util.Map;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchMuffler;
import gregtech.common.pollution.Pollution;
import moze_intel.projecte.utils.PELogger;

/**
 * Role 7 of {@link HatchRole} (<b>ordinal 6</b>; {"角色 7" is the 1-based name, R2}): the host's pollution leaves through
 * this hatch, reduced by this block's fixed ratio and gated by the shared clearance test.
 *
 * <p>A real, unregistered {@link MTEHatchMuffler} owned by {@link MTEHatchProjectEBase} and never ticked by GT. The host
 * machine reaches it through {@code mMufflerHatches}, which GT types as {@code List<MTEHatchMuffler>}
 * ({@code MTEMultiBlockBase.java:204}) and fills through {@code instanceof} ({@code addMufflerToMachineList} :2050-2060,
 * collected for this mod by {@code HatchRoles.pe$attach}); every read side is a plain cast on the same supertype - the
 * single muffler fast path (:791-805), the split across several mufflers (:806-827), the informational average
 * (:837-847) and the texture refresh of a structure check (:2455-2463). A subclass therefore passes all of them without
 * one injected line.</p>
 *
 * <p><b>Why the construction order matters, and why the null test is load bearing.</b>
 * {@code MTEHatchMuffler} has no settable reduction: it computes {@code pollutionReduction} in a <b>field
 * initializer</b> ({@code MTEHatchMuffler.java:29}, {@code private final int pollutionReduction =
 * calculatePollutionReduction(100)}), and the description string of :31 is derived from it. Instance initializers run
 * after the superclass constructor but <b>before</b> this class's own constructor body, so a virtual call from there
 * dispatches into {@link #calculatePollutionReduction(int)} while every field declared by this class is still
 * {@code null}. {@code mTier} is safe (a {@code final} field of {@code MTETieredMachineBlock} the super constructor has
 * already written); {@link #pe$host} is not, which is why the per-block ratio is read through a {@code == null} test
 * that falls back to GT's tier formula (R4).</p>
 *
 * <p><b>The tier guard is written out, not inherited.</b> GT returns the pollution unchanged below tier 2
 * ({@code MTEHatchMuffler.java:173-178}), i.e. such a muffler reduces nothing. The three blocks of the line are tier
 * 6/7/8 ({@code MTEHatchDarkMatterSuper.PE_TIER}, {@code MTEHatchRedMatterUltimate.PE_TIER},
 * {@code MTEHatchPanGalactic.PE_TIER}), so the reducing branch is the one that runs - but the guard is repeated here
 * instead of being relied upon, so a future low tier block degrades to GT's "no reduction" rather than to a formula GT
 * never promised for that tier.</p>
 *
 * <p><b>Switched off reduces nothing, and that is the <i>only</i> other input of the formula.</b> The role switch is
 * read through a null-safe call ({@code pe$host != null && ...}), because the same construction order that makes
 * {@code mTier} readable also means this class's own field is still {@code null} while the parent computes its
 * description. That null applies exactly once - to the parent's private {@code pollutionReduction}, which only feeds the
 * description string of :29-32 and which a port never shows - and every later call sees the real switch. So a muffler
 * whose role is off returns the pollution unchanged, the host machine keeps polluting (nothing is silently cleaned) and
 * {@code getAveragePollutionPercentage} (:837-847) reports it honestly.</p>
 *
 * <p><b>Two things are overridden, and only two.</b> {@link #calculatePollutionReduction(int)} - how much of the offered
 * pollution this block still lets out - and {@link #polluteEnvironment(MetaTileEntity, int)} - <b>where</b> it asks whether
 * it may vent at all. Both are the v4/v4-b design of PLAN §0.0 HOLD 1 and §3.5: the reduction becomes a fixed per-block
 * ratio (75% / 87.5% / 100%), and the "the front face must be empty" test of the parent is replaced by the shared
 * clearance test of {@link MTEHatchProjectEBase#pe$airClearancePasses()} (5³ / 7³ / unconditional). Everything else -
 * the vent particle, the position the pollution lands on, the settlement of the host's own {@code mPollution} - stays
 * GregTech's: {@code polluteEnvironment} still ends in the parent's {@code Pollution.addPollution} call, with the same
 * receiver, so the only thing that changed is the amount and the gate in front of it.</p>
 *
 * <p><b>为什么要多留一行 {@code pe$host == null}。</b>见 {@link #calculatePollutionReduction(int)} 的第 1 条（R4）：
 * 父类把结果算在字段初始化器里，那一刻本类的 {@code pe$host} 仍是 {@code null}。第一次调用（构造期那一次）会看到
 * {@code permille = -1}，于是落回 GT 公式——这正好是父类描述串要的答案；此后每一次真实排放都看得到宿主。同理，
 * {@link #polluteEnvironment(MetaTileEntity, int)} 的 null 也答"不能排气"，而不是 NPE。</p>
 *
 * <p><b>Nothing else is overridden on purpose.</b> There is no tick: the parent's {@code onPostTick} (:89-99) only
 * spawns client side particles, which the client - it never holds a port - must not do twice. The whole class therefore
 * costs one virtual call per vented pollution batch, with no scan of any kind (and the clearance scan itself only runs
 * when {@link #polluteEnvironment(MetaTileEntity, int)} is reached, i.e. when the host actually polluted).</p>
 */
public class MTEHatchMufflerPort extends MTEHatchMuffler implements HatchPort {

    /** The lowest tier GT's muffler formula reduces anything at; below it the pollution passes through unchanged. */
    public static final int PE_MIN_REDUCING_TIER = 2;

    /** GT's slope: every tier above 2 keeps another 12.5% of the pollution ({@code MTEHatchMuffler.java:177}). */
    public static final float PE_REDUCTION_PER_TIER = 12.5F;

    /**
     * The block this port belongs to. {@link #calculatePollutionReduction(int)} <b>may</b> read it, but only behind the
     * {@code == null} test: the parent's field initializer runs before this constructor body, so the first question
     * arrives while this field is still {@code null} (R4, see the class doc).
     */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchMufflerPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The most complete constructor of the parent, MTEHatchMuffler.java:47-50. No inventory: a muffler has no usable
        // slot (:67-82 rejects every one of them), and GT's own four argument constructor passes 0 as well (:43-45).
        super("pe.muffler", aTier, 0, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.MUFFLER;
    }

    /** A port whose role is switched off keeps its place in the machine list and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.MUFFLER);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchMufflerPort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- pollution

    /**
     * 减污：<b>宿主给千分比就走固定值，否则回落到 GT 的档位公式</b>（PLAN §3.5 第 1 条 + §0 第 2 条）。
     *
     * <p>顺序是写死的，四条都不能换：</p>
     * <ol>
     *   <li><b>{@code pe$host == null} 时绝不能碰它</b>（R4）。父类把结果算在<b>字段初始化</b>里
     *   （{@code MTEHatchMuffler.java:29}，{@code calculatePollutionReduction(100)}），而实例初始化器跑在父类构造器
     *   之后、本类构造器体之前——那一刻 {@code pe$host} 还是 {@code null}。所以这一行用三元先问宿主，null 时直接取
     *   {@link PeMufflerRefund#PE_REDUCE_PERMILLE_PARENT}（{@code -1}），后面走 GT 公式；</li>
     *   <li>{@code permille < 0} = 这里的方块没覆写 {@code pe$mufflerReductionPermille}（基类默认），也就是
     *   <b>今天的行为</b>：低于 2 级不减污（{@code MTEHatchMuffler.java:173-178}，那个守卫重复在这里而不是靠继承，
     *   好让将来一个低档方块降级成"不减排"而不是降到 GT 从没承诺过的一条公式上）；角色关掉也不减污
     *   （{@link #functional()}，同样 null 安全，理由同第 1 条）；</li>
     *   <li>{@code permille >= 0} = 固定比例：角色关掉不减污，角色开着就交给
     *   {@link PeMufflerRefund#pe$applyReduction(int, int)}（1000 = 100% → 排放 0）；</li>
     *   <li>诊断行保留，并加上 {@code permille=}，这样一条日志就能分清"GT 公式"与"固定比例"两种答案
     *   （{@code pe$debugReduction} 的 {@code reduction} 是<b>还排出去多少</b>，不是减掉多少）。</li>
     * </ol>
     *
     * <p><b>第 3 条怎么接的。</b>{@code permille >= 0} 分支现在只剩一行 {@link PeMufflerRefund#pe$applyReduction(int, int)}；
     * 前两个 {@code return} 与第 1/2 条一个字节都没动——{@code -1} 仍是"这个方块没覆写比例 = 沿用 GT 档位公式"，
     * 而构造期那一次（{@code pe$host == null}）也仍然落在 {@code -1} 上（R4）。</p>
     */
    @Override
    public int calculatePollutionReduction(int aPollution) {
        final int tier = mTier;
        final boolean roleOn = functional();
        final int permille = pe$host == null ? PeMufflerRefund.PE_REDUCE_PERMILLE_PARENT
            : pe$host.pe$mufflerReductionPermille();
        final int emitted;
        if (permille < 0) {
            // GT 的档位公式，逐字保留：低于 2 级或角色关掉 → 原样排放。
            emitted = tier < PE_MIN_REDUCING_TIER || !roleOn ? aPollution
                : (int) ((float) aPollution * ((100F - PE_REDUCTION_PER_TIER * ((float) tier - 1F)) / 100F));
        } else if (!roleOn) {
            emitted = aPollution;
        } else {
            // 固定比例：75% / 87.5% / 100%，不再用 GT 的 100-12.5*(tier-1)（PLAN §0.0 HOLD 1 第 1 条 + §0 第 2 条）。
            // pe$applyReduction 的返回值是"还排出去多少"，1000‰ 因此正好答 0——与父类喂给 Pollution.addPollution 的口径一致。
            emitted = PeMufflerRefund.pe$applyReduction(aPollution, permille);
        }
        if (GTHatchConfig.outputDebug()) pe$debugReduction(aPollution, emitted, tier, roleOn, permille);
        return emitted;
    }

    /**
     * 免堵判据的替换点：<b>只换"能不能排气"这一问，GT 的 {@code mPollution} 结算一行不动</b>（PLAN §2.1）。
     *
     * <p><b>为什么不调 {@code super}。</b>父类的实现（{@code MTEHatchMuffler.java:186-192}）就是本功能要替换的那一条：
     * 它要求 {@code getAirAtSide(getFrontFacing())}，也就是"消声仓正面必须空着"，而三档的设定是暗 5³ / 红 7³ /
     * 天界无条件（§0 第 1 条，与进气仓共用 {@link MTEHatchProjectEBase#pe$airClearancePasses()}）。调 {@code super}
     * 等于把旧判据又请回来，还多问一次空气。</p>
     *
     * <p><b>排放本身仍是 GT 的。</b>{@code Pollution.addPollution(getBaseMetaTileEntity(), ...)} 与父类同一个调用、
     * 同一个接收者（底座方块实体，所以污染落在方块所在区块），只是量换成 {@link #calculatePollutionReduction(int)}
     * 的答案——它已经包含"角色关掉 = 不减污"与三档固定比例两层。</p>
     *
     * <p><b>{@code mte} 与父类一样不使用。</b>它是主机控制器，而污染永远排在本方块所在的区块；签名保留是因为
     * GT 的调用点按这个形状调（{@code MTEMultiBlockBase} 的排气路径）。</p>
     *
     * <p><b>诊断行。</b>{@code GTHatchConfig.outputDebug()} 打开时，"哪一条判据放行 / 拦下"会各留一行，键按答案去重
     * （同一答案前 {@value #PE_OUT_REPEATS} 次逐条打印，之后每 {@value #PE_OUT_INTERVAL} 次一条），所以一个持续排气的
     * 主机不会刷屏，而"角色开着却永远不排"的那一次一定看得到：{@code no-host} = 端口没挂上，{@code blocked} =
     * 免堵扫描没找到空气（半径随档位），{@code vent} = 真的排了，印出 offered 与 emitted。</p>
     */
    @Override
    public boolean polluteEnvironment(MetaTileEntity mte, int pollutionAmount) {
        if (pe$host == null) {
            pe$debugPollution("vent|no-host", "[PEMuffler] vent refused: port not attached");
            return false;
        }
        // 免堵：暗 5³ / 红 7³ / 天界无条件，判据与进气仓共用同一个扫描（PLAN §0.0 HOLD 1 第 2 条）。
        if (!pe$host.pe$airClearancePasses()) {
            pe$debugPollution(
                "vent|blocked|" + pe$host.pe$airClearanceRadius(),
                "[PEMuffler] vent refused: no air in the clearance of r=" + pe$host.pe$airClearanceRadius()
                    + " offered=" + pollutionAmount);
            return false;
        }
        final int emitted = calculatePollutionReduction(pollutionAmount);
        Pollution.addPollution(getBaseMetaTileEntity(), emitted);
        pe$debugPollution(
            "vent|ok|" + pe$host.pe$airClearanceRadius(),
            "[PEMuffler] vent offered=" + pollutionAmount + " emitted=" + emitted);
        return true;
    }

    /** The one line of the vent path, deduplicated exactly like {@link #pe$debugReduction}'s answer table. */
    private static void pe$debugPollution(String answer, String line) {
        if (!GTHatchConfig.outputDebug()) return;
        try {
            pe$debug(answer, line);
        } catch (Throwable ignored) {
            // A diagnostic must not be able to change what the host is told.
        }
    }

    // ---------------------------------------------------------------- diagnostics (GTHatchConfig#outputDebug)

    /** How often one distinct answer of this path is printed before it goes quiet; the item path uses the same rule. */
    private static final int PE_OUT_REPEATS = 3;
    /** After that, every this many-th occurrence of the same answer is printed again. */
    private static final int PE_OUT_INTERVAL = 200;
    /** Upper bound of the answer table, so a diagnostic cannot grow a map without limit on a long running server. */
    private static final int PE_OUT_MAX_KEYS = 16;
    /** One counter per distinct answer; the key is the (tier, role, bucket) answer, never the pollution amount. */
    private static final Map<String, int[]> PE_OUT_SEEN = new HashMap<>();

    /**
     * <b>The one line that answers "is this muffler reducing anything, and is the role switch the reason".</b>
     * {@code reduction} is the value returned to GregTech, which for this family is the amount <b>still emitted</b>
     * ({@code MTEHatchMuffler.polluteEnvironment} :186-192 hands it straight to {@code Pollution.addPollution}, and
     * {@code MTEMultiBlockBase.getAveragePollutionPercentage} :837-850 reports it as {@code pollutionPercent}); the
     * offered amount is printed next to it so the two cannot be mixed up.
     *
     * <p>Called from the parent's field initializer as well ({@code MTEHatchMuffler} :29), where {@code roleOn} is
     * necessarily {@code false} because {@link #pe$host} is still null - that single line is the explanation of the
     * inherited description string, and every later line is a real vent.</p>
     */
    private void pe$debugReduction(int aPollution, int emitted, int tier, boolean roleOn, int permille) {
        try {
            final String answer = "reduction|" + tier + "|" + roleOn + "|" + permille + "|" + (emitted < aPollution);
            pe$debug(
                answer,
                "[PEMuffler] reduction=" + emitted
                    + " offered=" + aPollution
                    + " tier=" + tier
                    + " roleOn=" + roleOn
                    + " permille=" + permille
                    + (permille < 0 ? " (GT tier formula)" : " (fixed per mille)"));
        } catch (Throwable ignored) {
            // A diagnostic must not be able to change what the machine is told.
        }
    }

    /** Prints one answer the first {@value #PE_OUT_REPEATS} times, then every {@value #PE_OUT_INTERVAL}th of them. */
    private static void pe$debug(String answer, String line) {
        final int seen;
        synchronized (PE_OUT_SEEN) {
            int[] counter = PE_OUT_SEEN.get(answer);
            if (counter == null) {
                if (PE_OUT_SEEN.size() >= PE_OUT_MAX_KEYS) return;
                counter = new int[1];
                PE_OUT_SEEN.put(answer, counter);
            }
            seen = counter[0]++;
        }
        if (seen < PE_OUT_REPEATS || seen % PE_OUT_INTERVAL == 0) PELogger.logInfo(line);
    }
}
