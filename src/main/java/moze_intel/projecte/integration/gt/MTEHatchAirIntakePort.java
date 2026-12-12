package moze_intel.projecte.integration.gt;

import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gtPlusPlus.xmod.gregtech.api.metatileentity.implementations.MTEHatchAirIntake;

/**
 * Role 15 of {@link HatchRole}: the <b>air intake hatch</b>, GT++'s air supply
 * ({@code MTEHatchAirIntake.java:15}).
 *
 * <p><b>Why a subclass of GT++'s own hatch.</b> Same family as role 14 - {@code MTEHatchAirIntake} extends
 * {@code MTEHatchFluidGenerator} ({@code MTEHatchAirIntake.java:15}), which extends {@code MTEHatchInput}
 * ({@code MTEHatchFluidGenerator.java:23}) - but its own host list: GT++ keeps
 * {@code public ArrayList<MTEHatchAirIntake> mAirIntakes} ({@code GTPPMultiBlockBase.java:105}) and fills it through
 * {@code addAirIntakeToMachineList} (:675-681), which tests {@code instanceof MTEHatchAirIntake} (:677). The port passes
 * that test, so GT++ writes its own list.</p>
 *
 * <p><b>Which constructor.</b> The per-block one ({@code MTEHatchAirIntake.java:21-24}), never the registering one
 * (:17-19). The payload stays the parent's: 5,000 L every 20 ticks (:54-58) into a 128,000 L tank (:64-67), and air is
 * <em>dimension dependent</em> - nether air in the nether, plain air everywhere else (:41-52), read from the world of the
 * tile the port reports ({@code getBaseMetaTileEntity()}, i.e. the host's - see {@code MTEHatchProjectEBase#pe$attachPort}).</p>
 *
 * <p><b>Obstruction is the parent's own test.</b> {@code doesHatchMeetConditionsToGenerate} (:69-75) asks
 * {@code getAirAtSide(getFrontFacing())}: the block in front of the tile must be air. For a port that tile is the host
 * controller, so the question becomes "is the face the machine looks at free" - the closest equivalent a port has, and
 * the one thing that makes obstruction behave as a player expects ({@code addFluidToHatch} is skipped whole,
 * {@code MTEHatchFluidGenerator.java:127-142}).</p>
 *
 * <p><b>The tick is the host's.</b> {@code MTEHatchFluidGenerator.onPostTick} (:86-102) never runs for a non-tile, so
 * the block drives it from its own {@code onPostTick} while the role is on (see
 * {@code MTEHatchProjectEBase#onPostTick}). The air already drawn stays when the role is switched off
 * ({@link #functional()}), and the port keeps its place in {@code mAirIntakes} and {@code mInputHatches} so the structure
 * holds.</p>
 *
 * <p><b>Double registration is GT++'s, and stays exactly one per list.</b> {@code addToMachineList(IMetaTileEntity, int)}
 * puts an air intake into <b>both</b> lists ({@code GTPPMultiBlockBase.java:584-588}) - its own deliberate behaviour for
 * a stock hatch - and de-duplicates each list by identity and by position (:512-555). The port is registered through that
 * one adder and no other (see {@code HatchRoles.pe$registerPort}, case {@code PRIVATE_AIR}), so it lands in both lists once
 * and never a second time.</p>
 *
 * <p><b>Persistence.</b> The block writes this port into its own compound
 * ({@link MTEHatchProjectEBase#NBT_AIR_INTAKE}) through the parent's chain: the air ({@code MTEBasicTank.java:71-78}, key
 * {@code "mFluid"}) and the counters ({@code MTEHatchFluidGenerator.java:203-214}).</p>
 *
 * <p><b>三档数值与气路三态（本波新增）。</b>上面那段"payload 仍是父类的 5,000 L / 128,000 L"只对<b>没有覆写钩子</b>
 * 的方块成立：{@link #getCapacity()}、{@link #getAmountOfFluidToGenerate()}、{@link #getMaxTickTime()} 现在都先问
 * {@link MTEHatchProjectEBase#pe$airIntakeCapacity()} 一类的钩子，方块答 {@code -1} 才回落父类。免堵判据同理交给
 * {@link MTEHatchProjectEBase#pe$airClearancePasses()}（默认仍是父类正面判据），产出的流体由
 * {@link #getFluidToGenerate()} 按"维度 + 标记 + 三态模式"解析，并在换气时清罐（PLAN §2.3/R3/R6）。
 * 每个覆写的第一行都是 {@code pe$host == null} 的分支：父类的构造/字段初始化期就会问这几个数，而宿主字段那时还没赋值
 * （消声仓 R4 的同型坑）。</p>
 */
public class MTEHatchAirIntakePort extends MTEHatchAirIntake implements HatchPort {

    /** The block this port belongs to; the role switch is read through it. */
    private final MTEHatchProjectEBase pe$host;

    public MTEHatchAirIntakePort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchAirIntake.java:21-24: no meta tile id is burned.
        super("pe.air_intake", aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.AIR_INTAKE;
    }

    /** A port whose role is switched off keeps its place in the machine lists and does nothing (see {@link HatchPort}). */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(HatchRole.AIR_INTAKE);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchAirIntakePort(pe$host, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the role switch, on the read side

    /**
     * The same read gate as {@code MTEHatchReservoirPort#getFillableStack}: a switched-off role must not keep feeding the
     * recipe list out of the tank it filled before ({@code GTRecipe.java:1141}), and the air already drawn must survive the
     * switch (it is the port's own {@link #mFluid}, {@code MTEBasicTank.java:108-112}) - only the answer changes, not the
     * content. The port keeps its place in {@code mAirIntakes} and {@code mInputHatches} either way.
     */
    @Override
    public FluidStack getFillableStack() {
        return functional() ? super.getFillableStack() : null;
    }

    // ---------------------------------------------------------------- 角色 15 的三档数值、气路三态与免堵

    /**
     * 罐容量：问方块，{@code -1} 才回落父类的 128,000 L。
     *
     * <p><b>{@code pe$host == null} 那一行不是防御性编程。</b>父类的字段/构造链在本端口被 {@code new} 出来时就会
     * 问这几个数（{@link #pe$host} 在 {@code super(...)} 之后才赋值），消声仓的 R4 就是同一个坑的现成教训：
     * 端口构造期问到一个还没赋值的宿主字段，表现是结构检查崩溃而不是一条日志。</p>
     */
    @Override
    public int getCapacity() {
        if (pe$host == null) return super.getCapacity();
        final int capacity = pe$host.pe$airIntakeCapacity();
        return capacity > 0 ? capacity : super.getCapacity();
    }

    /** 每 20 tick 灌入的量：问方块，{@code -1} 才回落父类的 5,000 L（见 {@link #getMaxTickTime()}）。 */
    @Override
    public int getAmountOfFluidToGenerate() {
        if (pe$host == null) return super.getAmountOfFluidToGenerate();
        final int perFill = pe$host.pe$airIntakePerSecond();
        return perFill > 0 ? perFill : super.getAmountOfFluidToGenerate();
    }

    /**
     * 周期：三档都是 20 tick（{@link MTEHatchProjectEBase#PE_AIR_FILL_TICKS}），只有"沿用父类速率"时才问父类。
     *
     * <p>周期与"每秒"是一对：{@code getAmountOfFluidToGenerate()} 是<b>每周期</b>的量，父类按
     * {@code mProgresstime >= getMaxTickTime()} 触发（{@code MTEHatchFluidGenerator.java:94-100}）。
     * 所以"每秒 X L"= 周期 20 tick + 每周期 X L，两处必须同时覆写，单改一处会让速率差 20 倍。</p>
     */
    @Override
    public int getMaxTickTime() {
        if (pe$host == null) return super.getMaxTickTime();
        return pe$host.pe$airIntakePerSecond() > 0 ? MTEHatchProjectEBase.PE_AIR_FILL_TICKS : super.getMaxTickTime();
    }

    /**
     * 免堵判据：交给方块那一个共用方法（{@link MTEHatchProjectEBase#pe$airClearancePasses()}）。
     *
     * <p><b>不调 {@code super}</b>：父类的实现是 {@code getAirAtSide(getFrontFacing())}，对端口来说问的是主机
     * 控制器那一侧，而三档的新判据（±2 / ±3 / 无条件）在半径钩子里；基类默认值 {@code -1} 时由
     * {@code pe$airClearancePasses()} 自己走回同一个父类答案，所以"未覆写半径的方块行为不变"仍成立。
     * 也不在这里写 {@code getAirAtSide}——消声仓将来复用同一个方法，两处判据必须只有一份（PLAN §2.1/R7）。</p>
     *
     * <p><b>多气直排（PLAN §0.4 v5）：泛银河 + 稀有档答 {@code false}。</b>这一档的产物直接进角色 5、<b>不进罐</b>，
     * 而父类的整个产气周期就挂在这个判据上——{@code addFluidToHatch} 第一行问它，答 false 就直接返回
     * （{@code MTEHatchFluidGenerator.java:127-142}），所以罐<b>再也</b>不会被填。这是"存量恒 0"的第一道闸门；
     * 第二道在 {@link #onPostTick}（把切换前留在罐里的旧气体清掉），两道都在，是因为第一道只挡"新的进不来"。</p>
     */
    @Override
    public boolean doesHatchMeetConditionsToGenerate() {
        if (pe$host == null) return false;
        // 泛银河 + 稀有档：不产罐内气（产物走 MTEHatchProjectEBase#pe$multiRareOutlet 直接进角色 5）。
        if (pe$host.pe$airMultiRareTier()) return false;
        return pe$host.pe$airClearancePasses();
    }

    /**
     * 产出的流体：<b>方块所在维度 + 标记格 + 生效模式</b>三件事决定。
     *
     * <p><b>为什么必须自己重写。</b>SNL 的末地分支是注入在 {@code MTEHatchAirIntake.getFluidToGenerate} 的
     * <b>方法体</b>里的（{@code MixinMTEHatchAirIntake}，TAIL，{@code id == 1}）。本端口一旦覆写这个方法，父类的
     * 方法体不再执行，那条注入就被绕过了（Mixin 不链式作用于子类覆写）——所以末地那一支要在这里<b>等价重放</b>
     * （PLAN §2.3/R6），而不是"继承它"。</p>
     *
     * <p><b>这个答案会被问两次。</b>父类 {@code fill} 的硬门槛是
     * {@code aFluid.getFluid() != getFluidToGenerate()}（{@code MTEHatchFluidGenerator.java:155-160}），
     * 所以两次答案必须一致：判据只能是"世界维度 + 标记 + 有效模式"，不能掺随机数或一次性状态。</p>
     *
     * <p>世界为 null 时也要有答案（{@code getDescription()}/{@code getCustomTooltip()} 会问它，PLAN R13），
     * 所以第一个分支给的是气态普通空气而不是 NPE。</p>
     */
    @Override
    public Fluid getFluidToGenerate() {
        if (pe$host == null) return PeAirIntakeFluids.pe$fluid(PeAirIntakeRules.Kind.AIR, false);
        final IGregTechTileEntity base = getBaseMetaTileEntity();
        if (base == null || base.getWorld() == null) {
            return PeAirIntakeFluids.pe$fluid(PeAirIntakeRules.Kind.AIR, false);
        }
        final int mode = pe$host.pe$airModeEffective();
        final PeAirIntakeRules.Kind kind = PeAirIntakeRules.pe$kindFor(
            PeDimensionMarker.pe$token(pe$host.pe$dimensionMarker()),
            base.getWorld().provider.dimensionId);
        // 三态的唯一落点：稀有档走 NefariousGas、液态档走液态那一半材质、其余走气态（见 PeAirIntakeFluids#pe$fluidFor）。
        return PeAirIntakeFluids.pe$fluidFor(kind, mode);
    }

    /**
     * 换气/换液/换维度：<b>先把罐里的旧同族流体丢掉</b>，再交给父类。
     *
     * <p><b>不丢会怎样（PLAN R3）。</b>父类 {@code fill} 在罐里是<b>另一种</b>流体时直接返回 0 且永不清罐
     * （{@code MTEHatchFluidGenerator.java:155-160}、:178）。玩家切一次液态/换一枚维度标记，罐里那点旧气体就会让
     * 这个仓再也不进料——看起来是"角色开着但不产"，实际上是罐被打死锁了。所以只在
     * {@code aFluid} 就是当前该产的那一条时才清（别把主机倒进来的流体丢掉：那一支根本走不到这里）。</p>
     */
    @Override
    public int fill(FluidStack aFluid, boolean doFill) {
        if (pe$host == null) return super.fill(aFluid, doFill);
        if (doFill && aFluid != null && aFluid.getFluid() != null && aFluid.getFluid()
            .getID() > 0 && aFluid.getFluid() == getFluidToGenerate()) {
            final FluidStack held = super.getFillableStack();
            if (held != null && !held.isFluidEqual(aFluid)) {
                // 旧的同族流体（气态↔液态、主世界↔下界）在这里被丢弃；markDirty 让下一次存档看见这个空罐。
                setFillableStack(null);
                final IGregTechTileEntity base = getBaseMetaTileEntity();
                if (base != null) base.markDirty();
            }
        }
        return super.fill(aFluid, doFill);
    }

    /**
     * 物品信息里的三行内容 + 一行署名：容量/速率、免堵口径、气路模式。父类那四行是 GT++ 的默认值
     * （128,000 L / 5,000 L），与三档方块里已经没有一个是相符的，所以这里整体替换而不是追加。
     *
     * <p>数值取的是本端口自己的 {@link #getCapacity()}/{@link #getAmountOfFluidToGenerate()}/
     * {@link #getMaxTickTime()}（也就是已经算上端口与方块覆写的<b>最终答案</b>），不是方块字段：
     * 面板与 info 行读到的必须是同一对数。</p>
     */
    @Override
    public String[] getCustomTooltip() {
        if (pe$host == null) return super.getCustomTooltip();
        final int capacity = getCapacity();
        final int perFill = getAmountOfFluidToGenerate();
        final String clearance;
        final int radius = pe$host.pe$airClearanceRadius();
        if (radius < 0) clearance = "front face must be air";
        else if (radius == PeAirIntakeRules.PE_RADIUS_UNLIMITED) clearance = "no face check";
        else clearance = (2 * radius + 1) + "x" + (2 * radius + 1) + "x" + (2 * radius + 1) + " cube";
        final String mode = pe$host.pe$airModeEffective() == PeAirIntakeRules.PE_AIR_MODE_LIQUID ? "liquid"
            : pe$host.pe$airModeEffective() == PeAirIntakeRules.PE_AIR_MODE_RARE ? "rare" : "gas";
        return new String[] {
            "Draws the air of the surrounding dimension into the tank",
            "Capacity: " + capacity + " L, " + perFill + " L every " + getMaxTickTime() + " ticks",
            "Clearance: " + clearance + "; gas path: " + mode,
            "\u00a77Added by: \u00a72ProjectE" };
    }

    // ---------------------------------------------------------------- the tick the host drives

    /**
     * One tick of the parent's own cycle ({@code MTEHatchFluidGenerator.onPostTick} :86-102), called by the block because
     * GregTech never ticks a port. See {@link MTEHatchReservoirPort#onPostTick} for the full argument.
     *
     * <p>One extra guard over the reservoir's version: the parent's {@code getFluidToGenerate} dereferences the world of
     * the tile ({@code MTEHatchAirIntake.java:43-44}) and {@code doesHatchMeetConditionsToGenerate} dereferences the world
     * again (:71-74), so a port whose block is not (or no longer) in a world must not be driven at all - one check here
     * instead of an NPE inside GT++'s fill path.</p>
     */
    @Override
    public void onPostTick(IGregTechTileEntity aBaseMetaTileEntity, long aTick) {
        if (!functional()) {
            mProgresstime = 0;
            mMaxProgresstime = 0;
            return;
        }
        if (aBaseMetaTileEntity.getWorld() == null) return;
        // 多气直排（PLAN §0.4 v5）：泛银河 + 稀有档时罐<b>不进料</b>，父类那一拍整拍跳过。
        // 存量必须恒 0，所以切换前留在罐里的旧气体在这里丢掉——与 fill 里"切档丢旧流体"同一条规矩（见 {@link #fill}），
        // 区别只是这一次不是由某一条新流体触发的、而是由"这一档不再用罐"触发的。
        if (pe$host.pe$airMultiRareTier()) {
            if (super.getFillableStack() != null) {
                setFillableStack(null);
                aBaseMetaTileEntity.markDirty();
            }
            mProgresstime = 0;
            mMaxProgresstime = 0;
            return;
        }
        final boolean wasActive = aBaseMetaTileEntity.isActive();
        super.onPostTick(aBaseMetaTileEntity, aTick);
        aBaseMetaTileEntity.setActive(wasActive);
    }
}
