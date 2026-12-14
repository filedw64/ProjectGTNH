package moze_intel.projecte.integration.gt;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchMultiInput;

/**
 * The dark matter hatch has 25 manual fluid tanks under role 65. The red matter and pan-galactic hatches have 18 tanks
 * alongside the item slots under role 2, with the same switch and a separate GT fluid port.
 *
 * <p><b>Why the parent is {@code MTEHatchMultiInput} and not {@code MTEHatchInputHatch}.</b> The row's own Javadoc
 * ({@code HatchRole.MANUAL_FLUID_INPUT}) names {@code MTEHatchInputHatch}, and that class <b>does not exist</b> in the
 * GT5-Unofficial this project compiles against: the sources jar of {@code 5.09.51.482} contains
 * {@code gregtech/api/metatileentity/implementations/MTEHatchInput.java} and no {@code MTEHatchInputHatch} at all
 * ({@code unzip -l ...sources.jar | grep HatchInputHatch} = 0 hits). The 25-tank model therefore has to come from GT's own
 * multi-tank hatch, which is exactly that: {@code MTEHatchMultiInput extends MTEHatchInput} with a
 * {@code FluidStack[] mStoredFluid} of N independent tanks ({@code MTEHatchMultiInput.java:31-58}).</p>
 *
 * <p><b>Why the multi-tank model is not optional.</b> GT's recipe check reads an input hatch through a three-way
 * {@code instanceof} ladder ({@code MTEMultiBlockBase.getStoredFluidsForColor} :1700-1725): a {@code MTEHatchMultiInput}
 * contributes <em>every</em> non-null tank ({@code getStoredFluid()}), a {@code MTEHatchInputME} its network contents, and
 * anything else only {@code getFillableStack()} - <b>one</b> fluid. A port that merely kept its own {@code FluidTank[]}
 * would land in that last branch and the machine would see 1 of the 25 tanks.</p>
 *
 * <p><b>Why the capacity is an override of a constructor-time method.</b> {@code mCapacityPer} is
 * {@code public final int}, assigned in the parent's constructor from {@code getCapacityPerTank(aTier, aSlot)}
 * ({@code MTEHatchMultiInput.java:42, 52}), and the parent's {@code fill}/{@code drain}/{@code getCapacity} then read that
 * field. {@link #getCapacityPerTank(int, int)} uses the supplied tier because the parent calls it before the host field
 * has been set.</p>
 *
 * <p><b>It never ticks.</b> The port is a real {@code MTEHatch*} whose base tile is the block's forwarding view, not a tile
 * in the world (#GT-11), so nothing advances it and nothing here may need advancing: the tanks are written by the player (or
 * by whatever fills a {@code MTEHatchInput}) and read by the host. The parent's {@code onPostTick} clean-up therefore never
 * runs, which is why {@link #pe$writeToNBT} skips empty tanks itself instead of relying on it.</p>
 *
 * <p><b>Persistence is the host's.</b> A port is not a world tile, so no vanilla or GT NBT path saves its tanks. The host
 * writes them into its own compound ({@link MTEHatchProjectEBase#NBT_MANUAL_FLUID_INPUT}) through
 * {@link #pe$writeToNBT} - the fluid a player pumped in must survive a chunk unload, and nothing else would do it.</p>
 */
public class MTEHatchManualFluidInputPort extends MTEHatchMultiInput implements HatchPort {

    /**
     * Capacity of every one of the 25 tanks, in mB. The same number GT's own fluid input hatch uses for its top tier
     * ({@code 8000 * 2^10.64}); spelled out here because this row is 25 tanks of that size rather than a tier formula.
     */
    public static final int PE_TANK_CAPACITY = 12_800_000;

    /** Non-empty tanks of the port, one compound each: {@code tank} plus {@code fluid}. Empty tanks are not written. */
    public static final String NBT_TANKS = "tanks";
    public static final String NBT_TANK = "tank";
    public static final String NBT_FLUID = "fluid";
    /** The N the tag was written with: a block whose row width changed reads its tanks at the right offsets or not at all. */
    public static final String NBT_TANK_COUNT = "tankCount";

    /** What {@link #getStoredFluid()} answers while the role is switched off; never written to. */
    private static final FluidStack[] PE_NO_FLUIDS = new FluidStack[0];

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$tankCount;

    public MTEHatchManualFluidInputPort(MTEHatchProjectEBase host, int tankCount, int aTier, String[] aDescription) {
        // The per-block constructor of the parent, MTEHatchMultiInput.java:48-60: the tank array and the per-tank capacity
        // are allocated from these two numbers, and the inventory is the same count (the parent's fluid-cell slots).
        super("pe.manual_fluid_input." + tankCount, tankCount, aTier, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$tankCount = tankCount;
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return pe$fluidRole(mTier);
    }

    static HatchRole pe$fluidRole(int tier) {
        return tier == MTEHatchDarkMatterSuper.PE_TIER ? HatchRole.MANUAL_FLUID_INPUT : HatchRole.MANUAL_INPUT_4X4;
    }

    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(role());
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchManualFluidInputPort(pe$host, pe$tankCount, mTier, mDescriptionArray);
    }

    // ---------------------------------------------------------------- the tanks

    @Override
    public int getCapacityPerTank(int aTier, int aSlot) {
        return pe$capacityForTier(aTier);
    }

    static int pe$capacityForTier(int tier) {
        return tier == MTEHatchDarkMatterSuper.PE_TIER ? PE_TANK_CAPACITY : Integer.MAX_VALUE;
    }

    /** Capacity of one tank, as used by the GT fluid handlers. */
    public int pe$tankCapacity() {
        return mCapacityPer;
    }

    /** How many tanks this row carries; the block decides ({@link MTEHatchProjectEBase#pe$manualFluidSlots()}). */
    public final int pe$tankCount() {
        return pe$tankCount;
    }

    /**
     * The tanks GT reads ({@code MTEMultiBlockBase.getStoredFluidsForColor} :1705-1711), <b>emptied while the role is off</b>.
     *
     * <p>That gate is the whole switch for this row. The host puts the port into {@code mInputHatches} once and keeps it
     * there while the structure stands (see {@link HatchPort}); GregTech then walks that list and asks this method, so a
     * role switched off has to answer "no fluid" <em>here</em> or the machine would keep drinking from a row the player has
     * turned off. Nothing is dropped: the fluid stays in the parent's array and comes back the moment the role is switched
     * on again.</p>
     */
    @Override
    public FluidStack[] getStoredFluid() {
        return functional() ? super.getStoredFluid() : PE_NO_FLUIDS;
    }

    /**
     * 单罐视图：第一个非空罐，角色关着时答 {@code null}。
     *
     * <p>GT 自己的流体收集（{@code MTEMultiBlockBase#getStoredFluidsForColor}）有一条 {@code MTEHatchMultiInput} 分支、读的是 {@link #getStoredFluid()}数组，所以电力高炉能看见这个仓。</p>
     *
     * <p>但 GT++ 的蒸汽多方块基类（{@code MTESteamMultiBase#getStoredFluidsForColor}）把那个方法<b>整个重写了</b>：它遍历 {@code mInputHatches}并对每个 {@code MTEHatchInput}（包括本端口）只问 {@code getFillableStack()}。父类用单罐字段 {@code mFluid} 回答它，而那个字段只在 {@code MTEHatchMultiInput#onPreTick} 里被同步（{@code mFluid = getFluid()}）——<b>本类不是 base tile，GT 从不 tick 它</b>，所以那个字段恒为 null：蒸汽机器眼里这个仓是空的，报「未找到可用合成表」，而罐里明明有流体。</p>
     *
     * <p>直接从数组答第一个非空罐，就去掉了「必须先被 tick 一次」这个前提。角色开关仍然生效，与 {@link #getStoredFluid()} 同一条门。</p>
     */
    @Override
    public FluidStack getFillableStack() {
        if (!functional()) return null;
        final FluidStack first = getFluid();
        return first == null || first.amount <= 0 ? null : first;
    }

    /** One tank by index, <b>ignoring the role switch</b> - this is what persistence reads, and it must not lose fluid. */
    public FluidStack pe$tank(int aIndex) {
        return aIndex < 0 || aIndex >= pe$tankCount ? null : getFluid(aIndex);
    }

    /** Writes one tank by index, ignoring the role switch; {@code null} empties it. */
    public void pe$setTank(int aIndex, FluidStack aFluid) {
        setFluid(aFluid, aIndex);
    }

    // ---------------------------------------------------------------- persistence (the host writes the tag)

    /** Writes the non-empty tanks into the compound the host hands this method. */
    public void pe$writeToNBT(NBTTagCompound aNBT) {
        aNBT.setInteger(NBT_TANK_COUNT, pe$tankCount);
        final NBTTagList tanks = new NBTTagList();
        for (int i = 0; i < pe$tankCount; i++) {
            // Through the switch-free accessor: a role that happens to be off must not cost the player his fluid.
            final FluidStack stored = pe$tank(i);
            if (stored == null || stored.amount <= 0) continue;
            pe$appendTank(tanks, i, stored.writeToNBT(new NBTTagCompound()));
        }
        aNBT.setTag(NBT_TANKS, tanks);
    }

    static void pe$appendTank(NBTTagList tanks, int index, NBTTagCompound fluid) {
        final NBTTagCompound entry = new NBTTagCompound();
        entry.setInteger(NBT_TANK, index);
        entry.setTag(NBT_FLUID, fluid);
        tanks.appendTag(entry);
    }

    /** Keep legacy indexed saves. Validate the index and quantity before resolving a Forge fluid. */
    void pe$readTankEntries(NBTTagCompound tag, java.util.function.BiConsumer<Integer, NBTTagCompound> load) {
        final NBTTagList tanks = tag.getTagList(NBT_TANKS, 10);
        for (int k = 0; k < tanks.tagCount(); k++) {
            final NBTTagCompound entry = tanks.getCompoundTagAt(k);
            if (!entry.hasKey(NBT_TANK, 3)) continue;
            final int index = entry.getInteger(NBT_TANK);
            if (index < 0 || index >= pe$tankCount) continue;
            final NBTTagCompound fluid = entry.getCompoundTag(NBT_FLUID);
            final int amount = fluid.getInteger("Amount");
            if (amount > 0 && amount <= pe$tankCapacity()) load.accept(index, fluid);
        }
    }

    public void pe$readFromNBT(NBTTagCompound aNBT) {
        for (int i = 0; i < pe$tankCount; i++) pe$setTank(i, null);
        pe$readTankEntries(aNBT, (index, tag) -> {
            final FluidStack stored = FluidStack.loadFluidStackFromNBT(tag);
            if (stored != null) pe$setTank(index, stored);
        });
    }
}
