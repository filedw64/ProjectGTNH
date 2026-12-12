package moze_intel.projecte.integration.gt;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

import gregtech.api.enums.HatchElement;

/**
 * <b>The single source of truth of the hatch line.</b> Every GregTech hatch role a ProjectE block can ever play is one
 * row here, and the GUI switch, the per-block supported set, the structure whitelist and the port registration all read
 * this table - nothing else hard codes a role.
 *
 * <p><b>Three different questions, three different answers.</b></p>
 * <ul>
 * <li><i>Can this block play the role at all?</i> The block's own {@link MTEHatchProjectEBase#pe$supportedRoles()},
 * declared next to the block class. A role outside that set is hidden by the GUI and refused by the server side, so a
 * block can never be registered into a hatch family its own structure would not accept.</li>
 * <li><i>Is the role registered?</i> Only {@link GTHatchConfig#enabled()} and the block's persistent
 * {@code registeredRoles} set answer that. A role switched off in the GUI is still registered into the host multiblock
 * (and still occupies its slot), because removing it would make the host's structure fall apart as soon as a player
 * flips a switch. See {@code HatchRoles#pe$attach}.</li>
 * <li><i>Is the role functional?</i> That is the block's own bit, {@link MTEHatchProjectEBase#pe$isOn(HatchRole)}: a
 * switched off role stays in the list but its data path short-circuits.</li>
 * </ul>
 *
 * <p><b>Ordinals are the save format.</b> The block stores both sets as a bit mask over {@link #ordinal()}, so a row may
 * only ever be appended, never inserted or reordered. The same holds for {@link Target}, which is not persisted but is
 * switched over in {@code HatchRoles}. The mask is a {@code long[]} of {@link #words()} words - one bit per row, row
 * {@code n} in word {@code n >>> 6} at bit {@code n & 63} ({@link #word()}, {@link #bit()}) - because the table passed the
 * 64 rows a single {@code long} can hold in wave 25 (rows 64, 65 and 66: the wireless send bus, the manual fluid input and
 * the wireless send hatch). A {@code long} mask would have folded the 65th row onto bit 0, i.e. onto row 1, silently. There
 * are 67 rows today, and neither the save nor the GUI packet may assume there will never be more: both go through
 * {@link #words()} and the same codec ({@link #pe$readMask} / {@link #pe$writeMask}).</p>
 *
 * <p><b>Nothing is enabled by default:</b> a freshly placed block carries an empty registration mask, i.e. it is not a
 * hatch at all until the player switches a role on in its GUI.</p>
 *
 * <p>{@link #implemented()} only says whether this build has code behind the row; a placeholder is a switch that is
 * stored, synced and shown, and does nothing yet. That is what lets a port land without touching the GUI, the packet or
 * the NBT.</p>
 *
 * <p><b>The flag is written out per row and is never derived from {@link #wave()}.</b> Waves land row by row, so one
 * wave regularly lights a single row of a group while its neighbours stay dark: wave 3 added the fluid output (row 5) and
 * the muffler (row 7) while the two input rows 2 and 3 stayed placeholders for two more waves. A derived flag (one
 * "current wave" number compared against each row's number) cannot express that - it would light all three - which is why
 * every row carries its own boolean and {@link #wave()} is a display hint for the placeholder page only. Turning a row
 * on is therefore a deliberate edit to that row's literal, never a side effect of bumping a constant.</p>
 */
public enum HatchRole {

    /** 1 - super pattern input bus/assembly (240 or 720 pattern slots, decided by the block); implemented in wave 2. */
    PATTERN_INPUT("pattern_input", Target.INPUT_BUS, 2, true),
    /**
     * 2 - the manual input bus: plain item slots the player fills by hand, implemented in wave 5 by
     * {@code MTEHatchManualInputPort}.
     *
     * <p>The row keeps the name it was planned under, and it is the name the NBT and the bit order depend on - the
     * literal {@code manual_input_4x4} only decides the lang key, never a slot count. The <b>grid is decided by the block</b>
     * 4x4 / 6x6 / 8x8, i.e. 16 / 36 / 64 slots on the dark matter, the red matter and the pan-galactic hatch
     * ({@code MTEHatchProjectEBase.pe$manualSlots()}). Like every row of the dual input family it reaches the recipe check
     * through the block's {@code inventories()} and not through {@code mInputBusses}, because the block itself is what
     * GregTech collects.</p>
     */
    MANUAL_INPUT_4X4("manual_input_4x4", Target.INPUT_BUS, 5, true),
    /**
     * 3 - the super stocking input assembly (ME): items <b>and</b> fluids pulled out of the network on demand, implemented
     * in wave 5 by {@code MTEHatchStockingInputPort}.
     *
     * <p>Same family as row 2 - {@code IDualInputHatch}, collected from the block itself in
     * {@code addInputBusToMachineList} (:2076-2081) - and the two switches are independent bits of both persistent sets, so
     * one can be on while the other is off. The capacity is tiered by the block: 64 slots <b>per channel</b> on the red
     * matter hatch and 256 on the pan-galactic one ({@code MTEHatchProjectEBase.pe$stockingSlots()}). <b>Those two blocks
     * are the only carriers of this row</b> - wave 25 removed it from the dark matter hatch, whose scope shrank to an
     * early-game block, so the former 16-slot tier is gone.</p>
     */
    DUAL_INPUT_ME("dual_input_me", Target.INPUT_BUS, 5, true),
    /** 4 - the host's item output goes into the ME network; implemented in wave 1, the first row with code behind it. */
    ME_OUTPUT_BUS("me_output_bus", Target.OUTPUT_BUS, 1, true),
    /** 5 - the host's fluid output goes into the ME network; implemented in wave 3 by {@code MTEHatchOutputMEPort}. */
    ME_OUTPUT_HATCH("me_output_hatch", Target.OUTPUT_HATCH, 3, true),
    /**
     * 6 - <b>RETIRED: the wanted family exists only as Thaumcraft tile entities, and no block lists this row.</b>
     *
     * <p>The row stays because {@link #ordinal()} <i>is</i> the persisted bit position (see the class doc): deleting it
     * would shift every later row by one and silently rewrite the saved masks of existing blocks. No block lists it in
     * {@code pe$supportedRoles()}, so the GUI never draws it, the packet never carries it and nothing can switch it on;
     * {@link Target#THAUMIC_ESSENTIA} has no {@code HatchElement} either, so it is not whitelisted into any structure.</p>
     *
     * <p><b>Why it cannot be a port.</b> The family lives in goodgenerator as plain tiles:
     * {@code MTEEssentiaOutputHatch} extends {@code TileThaumcraft} (:15) and {@code MTEEssentiaOutputHatchME} (:22) is
     * its ME sibling, both registered as TileEntities ({@code goodgenerator/loader/Loaders.java:457-458}), and the host
     * ({@code MTELargeEssentiaSmeltery}) collects them through {@code ArrayList<MTEEssentiaOutputHatch>} plus
     * {@code addEssentiaOutputHatchToMachineList} (:288). There is no {@code MTEHatchEssentia*} anywhere in the tree, and
     * this mod's single superclass is an {@code MTEHatchOutputBus}: nothing of the wanted shape can be extended here, so
     * there is no interface to implement and not a port to write.</p>
     */
    ESSENTIA_OUTPUT_ME("essentia_output_me", Target.THAUMIC_ESSENTIA, 4, false),
    /** 7 - muffler hatch; implemented in wave 3 by {@code MTEHatchMufflerPort}. */
    MUFFLER("muffler", Target.MUFFLER, 3, true),
    /**
     * 8 - maintenance hatch; the tier behind it is decided by the block (configurable / primordial / celestial) and
     * implemented in wave 4 by {@code MTEHatchMaintenancePort}, one class for all three blocks. What the tier changes is
     * the host machine's recipe duration ({@code PEMaintenanceDuration}); the repair itself is identical on all three.
     *
     * <p>Like the reference block of the line (SNL's {@code CustomMaintenanceHatch}), the repair is <b>supply-free</b>:
     * the port claims GT's six tool flags at every inspection ({@code PeGtHatchRoleMixin.pe$claimMaintenance}) instead of
     * consuming duct tape, so a machine wearing this block repairs itself for free and never loses efficiency. That is also
     * what makes it safe to open the maintenance structure slot to this block
     * ({@code PeGtHatchRoleMixin.pe$collectMaintenance}): the machine can never be left unable to repair. What the tier
     * adds on top is the recipe duration, see {@link PEMaintenanceDuration}.</p>
     */
    MAINTENANCE("maintenance", Target.MAINTENANCE, 4, true),
    /**
     * 9 - debug uncertainty parser; host is TecTech's quantum computer ({@code MTEQuantumComputer.java:73}), implemented in
     * wave 7 by {@code MTEHatchUncertaintyPort}.
     *
     * <p><b>A private table of TecTech's own.</b> The machine names {@code HatchElement.Uncertainty} in its structure
     * ({@code MTEQuantumComputer.java:108}), but that is <b>TecTech's</b> enum ({@code TTMultiblockBase.HatchElement.Uncertainty}
     * :2030-2036), not GregTech's: its class argument is {@code MTEHatchUncertainty.class}, its adder is
     * {@code TTMultiblockBase.addUncertainToMachineList} (:1895-1909) and its {@code count()} is
     * {@code eUncertainHatches.size()} (:129). There is therefore no GT {@code HatchElement} of this family and
     * {@link Target#TT_UNCERTAINTY} carries {@code null} on purpose - this row must never be whitelisted into
     * {@code mteClasses()} ({@code HatchRoles.pe$whitelistFor} skips it by construction).</p>
     *
     * <p><b>What the port is.</b> A real subclass of that family ({@code MTEHatchUncertaintyPort extends
     * MTEHatchCreativeUncertainty}, the debug block of the same family, {@code MachineLoader.java:2519}), so the stock adder
     * writes the list itself once it is handed a tile view of the port; {@code HatchRoles.pe$registerPort}'s
     * {@link Target#TT_UNCERTAINTY} case is that call. The slot itself is opened by {@code PeGtUncertaintyMixin}, a HEAD
     * injection into the same adder - the element's whole decision is that adder
     * ({@code HatchElementBuilder.java:412} / :437), and this mod's block is an {@code MTEHatchOutputBus}, never that
     * family.</p>
     *
     * <p><b>One block, one entry.</b> The quantum computer forms only when the list holds <b>exactly one</b> parser
     * ({@code MTEQuantumComputer.java:219}: {@code eUncertainHatches.size() == 1}), and the stock adder appends
     * unconditionally (:1906). The registration therefore asks the machine through {@link PeUncertaintyHatchList} whether the
     * port is already in the list before it calls the adder, so a structure shape that visits the same position twice cannot
     * turn one block into two entries - the count of :2036 stays "one per block".</p>
     */
    UNCERTAINTY_PARSER("uncertainty_parser", Target.TT_UNCERTAINTY, 7, true),
    /**
     * 10 - catalyst hatch; host is GT++'s ExxonMobil chemical plant ({@code MTEChemicalPlant}), implemented in wave 6 by
     * {@code MTEHatchCatalystPort}.
     *
     * <p>A <b>private table</b>: the host types its list to {@code MTEHatchCatalysts} and fills it with an adder of its own
     * ({@code MTEChemicalPlant.java:109} / :541-551), so there is no {@code HatchElement} to whitelist - the port is a
     * real subclass of that family and {@code HatchRoles.pe$registerPort} hands it to the host's own adder through a tile
     * view. The slot is opened by {@code PeGtChemicalPlantMixin}.</p>
     */
    CATALYST("catalyst", Target.PRIVATE_CATALYST, 6, true),
    /**
     * 11 - bulk catalyst hatch; host is the quantum force transformer ({@code MTEQuantumForceTransformer}), implemented in
     * wave 6 by {@code MTEHatchBulkCatalystPort}.
     *
     * <p>The same shape as row 10 with GT's own class instead of GT++'s: the host's catalyst family is a private enum
     * ({@code MTEQuantumForceTransformer.java:660-669}) over
     * {@code private final ArrayList<MTEHatchBulkCatalystHousing> catalystHounsings} (:95), filled by
     * {@code addCatalystHousingToMachineList} (:649-658). The port is a subclass of that family, and the slot is opened by
     * {@code PeGtQftCatalystMixin}.</p>
     */
    BULK_CATALYST("bulk_catalyst", Target.PRIVATE_BULK_CATALYST, 6, true),
    /**
     * 12 - data orb repository; host is GT++'s large elemental replicator ({@code MTEElementalDuplicator}), implemented in
     * wave 7 by {@code MTEHatchDataOrbPort}.
     *
     * <p>The same shape as rows 10 and 11 with the GT++ family of the elemental duplicator: the host types its list to
     * {@code MTEHatchElementalDataOrbHolder} ({@code MTEElementalDuplicator.java:57}) and the only writer is its own
     * <b>private</b> {@code addDataOrbHatch} (:246-263), which hands the object to
     * {@code addToMachineListInternal} ({@code GTPPMultiBlockBase.java:521}). A private adder cannot be handed a tile view
     * from the outside, so this row is the one place of the line where the host gets a mixin of its own
     * ({@code PeGtElementalDuplicatorMixin}) - and it still only re-opens the method, so the list write itself stays
     * inside GT++ code (see {@code PeDataOrbAdder}).</p>
     */
    DATA_ORB("data_orb", Target.PRIVATE_DATA_ORB, 7, true),
    /**
     * 13 - data access hatch; hosts are the assembly line ({@code MTEAssemblyLine}), the drill
     * ({@code MTEDrillerBase}), the data bank ({@code MTEDataBank}) and the advanced assembly line
     * ({@code MTEAdvAssLine}), implemented in wave 7 by {@code MTEHatchDataAccessPort}.
     *
     * <p>One port, four hosts, because all four hold the same GT family in a list of their own and dispatch on
     * {@code getMetaTileEntity()}: {@code MTEAssemblyLine.java:70/414-423}, {@code MTEDrillerBase.java:691/732-741},
     * {@code MTEDataBank.java:62/229-262} and {@code MTEAdvAssLine.java:196/216-225}. The slot count is not decided by
     * this row: it is the parent's own formula ({@code MTEHatchDataAccess.java:47-49}, 4 slots on tier 4 and 16 above),
     * so every block of this line carries 16 data sticks.</p>
     *
     * <p>All four adders are public, so the port reaches every list by the ordinary route
     * ({@code HatchRoles.pe$registerPort} hands the host its own adder plus a tile view); what needs a patch is only the
     * <em>slot</em>, because each adder tests {@code instanceof MTEHatchDataAccess} on the block's MTE.</p>
     */
    DATA_ACCESS("data_access", Target.PRIVATE_DATA_ACCESS, 7, true),
    /**
     * 14 - water intake hatch, implemented in wave 8 by {@code MTEHatchReservoirPort}.
     *
     * <p><b>A standard family with a private row.</b> The host side is GregTech's own
     * {@code HatchElement.InputHatch} ({@code HatchElement.java:44-48}: {@code MTEHatchInput.class}, adder
     * {@code MTEMultiBlockBase::addInputHatchToMachineList} :2108-2122, {@code count()} = {@code mInputHatches.size()}),
     * and {@code MTEHatchReservoir} is an input hatch ({@code MTEHatchReservoir.java:15} -> {@code MTEHatchFluidGenerator}
     * :23 -> {@code MTEHatchInput}) - so the port needs no private list at all. What it does <b>not</b> get is a
     * whitelisted {@code mteClasses} entry: the element's class argument is {@code MTEHatchInput.class} and this mod's
     * block is an {@code MTEHatchOutputBus}, so the slot is opened by one HEAD injection into that same adder
     * ({@code PeGtHatchRoleMixin.pe$collectInputHatch}) and the port lands in {@code mInputHatches} through the stock
     * body. The target stays a private one ({@code element() == null}) because that gate names this row and never the
     * element.</p>
     */
    WATER_INTAKE("water_intake", Target.PRIVATE_WATER, 8, true),
    /**
     * 15 - air intake hatch, implemented in wave 8 by {@code MTEHatchAirIntakePort}.
     *
     * <p><b>A GT++ table of its own.</b> The host keeps {@code public ArrayList<MTEHatchAirIntake> mAirIntakes}
     * ({@code GTPPMultiBlockBase.java:105}), its element is {@code GTPPMultiBlockBase.HatchElement.AirIntake} (:1564-1570)
     * and its only writer is {@code addAirIntakeToMachineList} (:675-681, the {@code instanceof} at :677). The port is a
     * real {@code MTEHatchAirIntake}, so GT++ writes its own lists - and its stock {@code addToMachineList} body puts an air
     * intake into {@code mAirIntakes} <b>and</b> {@code mInputHatches} (:584-588), once per list (:512-555 de-duplicates).
     * That double registration is GT++'s own and is kept; what must not happen is a second route on top of it, which is why
     * the register case calls that one adder and nothing else. The slot is opened by {@code PeGtAirIntakeMixin}.</p>
     */
    AIR_INTAKE("air_intake", Target.PRIVATE_AIR, 8, true),
    /**
     * 16 - cloud computing data client hatch, implemented in wave 8 by {@code MTEHatchWirelessInputPort}.
     *
     * <p><b>A private table of TecTech's, the same one the server row uses from the other end.</b> The hosts collect the
     * family with TecTech's own {@code HatchElement.InputData} ({@code TTMultiblockBase.java:2053-2058}) whose only writer
     * is the public {@code addDataInputToMachineList} (:1954-1968, the {@code instanceof MTEHatchDataInput} at :1962); the
     * machines that offer it are the quantum computer ({@code MTEQuantumComputer.java:109}), the research station
     * ({@code MTEResearchStation.java:134}), the network switch ({@code MTENetworkSwitch.java:102} / :104) and its
     * advanced variant ({@code MTENetworkSwitchAdv.java:124}). The list is {@code protected ArrayList<MTEHatchDataInput>
     * eInputData} (:134), so the port is de-duplicated through {@link PeDataInputList} - the machines sum every entry of
     * that list into their output ({@code MTEQuantumComputer.java:336-341}). The slot is opened by
     * {@code PeGtTTHatchRoleMixin}'s injection into that adder, and a block that also registers the server row leaves the
     * slot to it ({@link HatchRoles#pe$cloudClientSlot}): the quantum computer offers {@code InputData} before its
     * wireless output element, so the pair belongs on two blocks.</p>
     *
     * <p><b>The amount is a parameter of the block</b> ({@code MTEHatchProjectEBase#NBT_REQUIRED_COMPUTATION}, default
     * {@value MTEHatchProjectEBase#PE_COMPUTATION_DEFAULT}, range
     * {@value MTEHatchProjectEBase#PE_COMPUTATION_MIN}..{@value MTEHatchProjectEBase#PE_COMPUTATION_MAX}) and is edited in
     * this row's pane of the role panel, not in a container page: the port copies it into the field its parent's download
     * reads ({@code MTEHatchWirelessComputationInput#requiredComputation}, :43 and :78-88) once per tick.</p>
     */
    CLOUD_CLIENT("cloud_client", Target.PRIVATE_CLOUD, 8, true),
    /**
     * 17 - cloud computing data server hatch, implemented in wave 8 by {@code MTEHatchWirelessOutputPort}.
     *
     * <p><b>A private table of TecTech's.</b> The quantum computer keeps {@code private final
     * ArrayList<MTEHatchWirelessComputationOutput> eWirelessComputationOutputs} ({@code MTEQuantumComputer.java:78}), its
     * element is a private enum (:598-616) and its only writer is the public
     * {@code addWirelessDataOutputToMachineList} (:500-516), which adds to that list and to the inherited
     * {@code eOutputData} ({@code TTMultiblockBase.java:135}) in one expression (:512-513). The port is a real
     * {@code MTEHatchWirelessComputationOutput}, so the stock body writes both lists; the slot is opened by
     * {@code PeGtWirelessOutputMixin}, and the "already there?" test reads {@code eOutputData} through
     * {@link PeDataOutputList} because the adder appends unconditionally while the machine divides a computation by that
     * list's size (:343).</p>
     */
    CLOUD_SERVER("cloud_server", Target.PRIVATE_CLOUD, 8, true),
    /**
     * 18 - debug data hatch: the machine's <b>creative computation source</b>, implemented in wave 13 by
     * {@code MTEHatchDebugDataPort}; only the celestial chamber carries it
     * ({@code MTEHatchPanGalactic.pe$supportedRoles()}).
     *
     * <p><b>What the row is.</b> The structure-side twin of GT5U's "Debug数据仓"
     * ({@code tectech/thing/metaTileEntity/hatch/MTEHatchCreativeData.java:31}, registered as
     * {@code MetaTileEntityIDs.DebugDataHatch(15496)} and named in
     * {@code MetaTileEntityLoader.java:2503-2504}): a hatch that <em>is</em> the computation its machine runs on - no
     * cloud, no owner, nothing consumed. The amount is the block's parameter
     * ({@code MTEHatchProjectEBase#NBT_DEBUG_COMPUTATION}, default
     * {@value MTEHatchProjectEBase#PE_DEBUG_COMPUTATION_DEFAULT}, range
     * {@value MTEHatchProjectEBase#PE_DEBUG_COMPUTATION_MIN}..{@value MTEHatchProjectEBase#PE_DEBUG_COMPUTATION_MAX}) and
     * is typed into this row's pane of the role panel, not into a container page.</p>
     *
     * <p><b>Why the class of that name cannot be reused.</b> In this GregTech version the creative hatch is an
     * {@code MTEHatchDataConnector<QuantumDataPacket>} - the <b>parent</b> of the family - and it delivers by walking a
     * painted data pipe ({@code MTEHatchCreativeData.moveAround} :88-100). TecTech's structure element is the <b>sibling</b>:
     * {@code HatchElement.InputData} ({@code TTMultiblockBase.java:2053-2058}) and its only writer
     * {@code addDataInputToMachineList} (:1954-1968) dispatch on {@code instanceof MTEHatchDataInput} (:1962), so no
     * structure element collects the creative hatch and no public adder takes it. The row is therefore filled by a real
     * {@code MTEHatchDataInput} subclass, whose tile view the stock adder writes into {@code eInputData}
     * ({@code TTMultiblockBase.java:134}) itself - the same route row 16 takes from the other end
     * ({@code PeGtTTHatchRoleMixin.pe$collectDataInput}).</p>
     *
     * <p><b>One {@code InputData} slot, two rows.</b> Rows 16 and 18 belong to one TecTech family, so the slot gate answers
     * for both ({@link HatchRoles#pe$cloudClientSlot}) and a block claims it once. The two rows do not meet in practice:
     * row 16 is carried by the dark matter and red matter blocks ({@code MTEHatchDarkMatterSuper.pe$supportedRoles()},
     * {@code MTEHatchRedMatterUltimate.pe$supportedRoles()}) and this one by the celestial block alone.</p>
     */
    DEBUG_DATA_HATCH("debug_data_hatch", Target.PRIVATE_CLOUD, 13, true),
    /**
     * 19 - infinite parallel, implemented in wave 10 by {@link PeBigParallelHelper} and {@link PeBigParallel}.
     *
     * <p><b>What the row changes.</b> Nothing about this block: it is not a hatch family and it owns no slot of any
     * structure. What it changes is the <em>host machine's</em> parallel ceiling - with this row switched on, the machine
     * this block sits in may ask for up to the {@code int} ceiling in parallels instead of the figure its own
     * {@code getTrueParallel()} reports, and GregTech's own settlement decides what really runs. The row is therefore read
     * by an injection into {@code ProcessingLogic}, never by a GT hatch list, which is why
     * {@link HatchRoles#pe$registerPort} has no case for it and {@code MTEHatchProjectEBase#pe$ensurePorts} creates no
     * port.</p>
     *
     * <p><b>Why it still needs a structure slot.</b> A block that reaches no list is still a block the host has to accept,
     * and the only thing that accepts it is a {@code HatchElement}'s whitelist - so the row names {@link
     * Target#OUTPUT_BUS}, the widest family of every multiblock that can carry an output, and the existing
     * {@code ME_OUTPUT_BUS} row already puts this mod's block class into it. No new whitelist entry is created by this
     * row; the position it occupies is an output-bus slot of the host, and the block declares itself to that host through
     * {@link HatchRoles#pe$attach} (which is also where {@link PeBigParallel#remember} is written).</p>
     *
     * <p><b>It no longer depends on any other row</b> (decoupled in wave 25). A huge batch produces far more than the host's
     * own output rooms hold, and that output leaves through whatever destination the block carries: the ME output bus
     * ({@link #ME_OUTPUT_BUS}) where that row still exists, the <b>wireless send bus</b> ({@link #WIRELESS_SEND_BUS}) on the
     * dark matter hatch, or the host machine's own output rooms. The pair with {@link #ME_OUTPUT_BUS} used to be locked in
     * both directions - refuse to enable this row while that one was off, refuse to stop or release that one while this row
     * was on ({@code pe$refuseDependency}) - and all three gates were deleted with wave 25
     * ({@code MTEHatchProjectEBase#pe$applyFromGui} :2698-2702), because the dark matter block carries no role 4 at all and
     * an interlock would have left this row permanently unsupported there.</p>
     *
     * <p><b>Off is the default and off is free.</b> A freshly placed block carries an empty registration mask, and
     * {@code gt_hatch.cfg: bigParallel} defaults to {@code false}; either one alone keeps the machine's parallel ceiling
     * exactly where GregTech put it.</p>
     */
    INFINITE_PARALLEL("infinite_parallel", Target.OUTPUT_BUS, 10, true),
    /**
     * 20 - probability collapse: the exact-expectation mode of the big-batch settlement, <b>carried by the red matter hatch
     * only since this version</b>.
     *
     * <p><b>Which block carries it.</b> {@code MTEHatchRedMatterUltimate.pe$supportedRoles()} still declares this row; the
     * pan-galactic hatch dropped it ({@code MTEHatchPanGalactic.pe$supportedRoles()}) because row 21 is the wider rule on that
     * same block. A leftover bit for this row on that block is <b>not</b> turned into row 21: the migration that did so was
     * deleted before it ever shipped, and load only clips the bit away
     * ({@code MTEHatchProjectEBase#pe$migrateRoles()}). Nothing about that change touches the ordinal, which is the persisted
     * bit and stays where it was.</p>
     *
     * <p><b>What the row changes.</b> {@code PeBigRecipeHelper} books every chanced output as its exact expectation over an
     * integral batch ({@code PeBigProducts#exactMultiple}): the parallel count is pulled down to the smallest multiple that
     * makes each output a whole number, so the machine's figures are the average the player expects rather than one sample of
     * the roll. {@link #MULTIVERSE_COLLAPSE} replaces that with certainty, which is why the two rows never apply together.</p>
     */
    PROBABILITY_COLLAPSE("probability_collapse", Target.OUTPUT_BUS, 11, true),
    /**
     * 21 - multiverse collapse: <b>the superset of row 20</b> - every chanced product drops instead of being produced as its
     * exact expectation - and, since this version, <b>the only one of the two rows the pan-galactic hatch carries</b>
     * ({@code MTEHatchPanGalactic.pe$supportedRoles()}); the red matter hatch does not declare it at all
     * ({@code MTEHatchRedMatterUltimate.pe$supportedRoles()}).
     *
     * <p><b>Where it is read.</b> {@code PeBigRecipeHelper} asks for the certain mode first and only keeps row 20's exact mode
     * when this row is absent, and the host lookup prefers a block carrying this row over one carrying row 20
     * ({@code PeGtBigParallelMixin}). No load path moves a row 20 bit here any more - the migration was deleted before
     * release - so a pan-galactic mask keeps only the bits its own {@code pe$supportedRoles()} declares.</p>
     */
    MULTIVERSE_COLLAPSE("multiverse_collapse", Target.OUTPUT_BUS, 11, true),
    COSMIC_ENERGY("cosmic_energy", Target.ENERGY, 11, true),
    BOUNDLESS_HARMONY("boundless_harmony", Target.OUTPUT_BUS, 11, true),
    CELESTIAL_DIVERGENCE("celestial_divergence", Target.OUTPUT_BUS, 11, true),
    SPACETIME_STASIS("spacetime_stasis", Target.OUTPUT_BUS, 12, true),
    HYPERSPACETIME_BOOST("hyperspacetime_boost", Target.OUTPUT_BUS, 12, true),
    /**
     * 27 - mathematical space spectral decomposition, implemented by {@code PeSpectralOutputs} at every settlement
     * boundary: <b>the boost is ceil(n^E) per output type</b>, a real power over the merged amount
     * ({@code PeHatchArithmetic.power}, integer exact, no {@code double} on the path) and no longer the linear 5n/4 this
     * row started as.
     *
     * <p><b>E is the player's number, not a constant of the row.</b> It is typed into the role panel of the block carrying
     * this row ({@code MTEHatchProjectEBase#pe$spectralExponent}), 0.50 to 1.50 in steps of 0.05, default 1.25 - so 5/4 is
     * only that default and not the rule. The block stores it in milli-units and snaps every write to the grid
     * ({@code PeHatchArithmetic.snapExponent}), which is what keeps the exponent an integer from the text field to the
     * ceiling. <b>Row 28 is not adjustable in the same way:</b> the red matter block's atomic analysis pays the fixed
     * ceil(5n/4) of {@code PeHatchArithmetic.atomSpectral} and has no exponent field of its own.</p>
     *
     * <p><b>One rounding, done before the ledger.</b> The ceiling is taken of the <em>merged</em> per-type total, not once
     * per recipe and not once per deposit: the equal item types and the equal fluids are summed first, the rule is
     * resolved once, and the rounded figure is what the output ledger is booked with. A batch of ten recipes producing
     * the same item is therefore one amount with one ceiling, which is the whole reason the rule reads ceil(n^E) and
     * not "each stack times something".</p>
     *
     * <p><b>Several hatches do not stack.</b> The row is read through {@code PeCelestialModules.spectralRule}, which
     * answers with <em>one</em> {@code PeSpectralRule} for the machine - the role <em>and</em> the exponent it must be paid
     * with, so the two can never disagree about which formula applies; two or three blocks carrying this row round the same
     * total once, and the connected modules inherit the role from the controller instead of multiplying it.</p>
     */
    SPECTRAL_DECOMPOSITION("spectral_decomposition", Target.OUTPUT_BUS, 12, true),
    /**
     * 28 - the atomic spectral analysis system, implemented in wave 14: <b>the linear ceil(5n/4) rule row 27 used to
     * carry</b>, moved down into a row of its own. {@code PeHatchArithmetic.atomSpectral} is the old {@code spectral}
     * body unchanged, so the "+25%, rounded up" ceiling keeps exactly the behaviour every save and every wiki entry
     * about the spectral hatch already describes.
     *
     * <p><b>Why it is appended and never written next to row 27.</b> {@link #ordinal()} is the persisted bit (class doc):
     * a row inserted before row 27 would move that row's mask bit and silently rewrite the saved switches of every block
     * that already has role 27 on - the block would come back from a save with the wrong role enabled. Appending at
     * ordinal 27 leaves bits 0..26 untouched, which is the only place this row can be added at no cost to old saves.</p>
     *
     * <p><b>Why it does not stack with the pan-galactic power rule.</b> The two rows exist because they belong to two
     * different blocks - this one to the red matter hatch, row 27 to the celestial one - and one structure can end up
     * carrying both. The decision is taken once per machine in {@code PeCelestialModules.spectralRule(IVoidable)}: row 27
     * wins whenever it is present - and it brings its own panel exponent with it - and this row then does not apply
     * <em>at all</em>, so its fixed ceil(5n/4) is not paid either. Two ceilings are never multiplied
     * together, because a product would be a rule neither row documents and neither GUI page could explain.</p>
     */
    ATOM_SPECTRAL("atom_spectral", Target.OUTPUT_BUS, 14, true),
    /**
     * 29 - the second self compression stack: the one row of this table that is <b>exclusive inside a structure</b>
     * instead of additive. A block carrying it claims exactly one {@code RecipeMap} out of the maps its host offers, and
     * its data path then serves only that map; when two blocks of the same structure claim the same map, one of them
     * keeps the claim (the block at the lowest {@code (x,y,z)}) and the other is told who holds it instead of silently
     * doing nothing.
     *
     * <p><b>Only the pan-galactic hatch carries it</b> ({@link MTEHatchPanGalactic#pe$supportedRoles()}); the dark and
     * red matter tiers keep their purely additive rows. The claim is persisted as the map's unlocalized name rather than
     * as an index, so a map that GT renames or removes degrades back to "nothing claimed" instead of to some unrelated
     * map.</p>
     *
     * <p><b>Why this has to stay a standard {@link Target}.</b> The arbitration has to find the other blocks of the same
     * structure, and it finds them through the host's own typed hatch list ({@code PeBigParallel.attached()}). A private
     * family - the rows whose {@code Target} is null - is collected by a per-machine adder and never enters that list, so
     * {@code attached()} would answer false for every block including the asking one, and the exclusion would degrade to
     * "everyone may claim everything". {@code OUTPUT_BUS} is what puts this block where that lookup can see it.</p>
     */
    SECOND_SELF_STACK("second_self_stack", Target.OUTPUT_BUS, 15, true),
    /**
     * 30 (ordinal 29, i.e. the persisted bit) - the entropy-zero cooling module: the hot ingot a blast furnace produces
     * leaves this block as the <b>cooled ingot of the same material</b>.
     *
     * <p><b>Why a row of its own instead of a mode switch on one row.</b> A mode would need a second persisted value next
     * to the two masks, and a switched off row would then mean two different things - a clear bit, and a set bit whose mode
     * is "off" - so every reader of {@code pe$roleEnabled(HatchRole)} would have to ask the mode as well. A bit is the whole
     * state this class already stores, and one row per rewrite keeps {@link #HOT_INGOT_HEAT_TRANSFER} a plain alternative
     * instead of a variant of the same switch.</p>
     *
     * <p><b>Only the pan-galactic hatch carries it</b> ({@link MTEHatchPanGalactic#pe$supportedRoles()}); the dark and the
     * red matter tiers keep their purely additive rows, so a mask that holds this bit there is clipped away on load instead
     * of being honoured ({@code MTEHatchProjectEBase#pe$migrateRoles()}).</p>
     *
     * <p><b>Why {@link Target#OUTPUT_BUS}.</b> The rewrite belongs to the block's own output path, and this block is not a
     * port of a private family: the family that opens a structure slot for it is the one its output already names - the very
     * slot {@link #ME_OUTPUT_BUS} opens, so the row brings no whitelist entry of its own.</p>
     *
     * <p><b>It excludes {@link #HOT_INGOT_HEAT_TRANSFER}.</b> Both rewrite the same product stack, one into a solid ingot
     * and one into a fluid, so only one of them can describe what leaves the block; letting the settlement choose per
     * iteration would make the result depend on a list order rather than on what the player switched on. The server refuses
     * the second switch and says why ({@code MTEHatchProjectEBase#pe$rival}).</p>
     *
     * <p><b>Off is the default and off is free.</b> A freshly placed block carries an empty mask, and a bit nobody set
     * leaves a hot ingot a hot ingot. The settlement side reads the row through {@code pe$roleEnabled(HatchRole)} and lives
     * in the conversion pass, not here.</p>
     */
    HOT_INGOT_ZERO_COOLING("hot_ingot_zero_cooling", Target.OUTPUT_BUS, 15, true),
    /**
     * 31 (ordinal 30, i.e. the persisted bit) - the lossless heat transfer module: a product the block emits as an
     * <b>ingot or a nugget</b> leaves as <b>that material's molten metal</b> - 144 mB per ingot (hot, or already cooled)
     * and 16 mB per nugget, i.e. the nine-nuggets-to-an-ingot ratio read as volume - so the metal a product carries is
     * not thrown away with its shape but arrives where a fluid output can take it.
     *
     * <p><b>Why the form decides, not the temperature.</b> The row asks for the form the block's products leave in, and
     * every ingot and every nugget a furnace produces stands for one fixed volume, so the rewrite covers all of them
     * rather than the hot ones alone: a row that is already a cooled ingot, or a nugget next to it, becomes the same
     * metal in liquid form. A dust, plate, block, gem, gear or wire carries no such volume - a block is 1296 mB, but what
     * is a gem? - so those rows are left exactly as they are, and so is a row whose material has no
     * {@code mStandardMoltenFluid} or whose prefix GT cannot place. Leaving a row alone costs one conversion; inventing a
     * volume for it creates or destroys metal.</p>
     *
     * <p><b>Where the ratio lives.</b> Which prefix means how many millibuckets is one answer, held once
     * ({@code PeHotIngotConversion#millibucketsPerUnit}), and the settlement pass asks it for the array half and for the
     * {@code BigInteger} ledger half alike. A second table here would drift from that one, and the drift would show as a
     * single settlement leaving molten metal in its stack half and solid metal in its ledger half. The row above keeps
     * its narrower reading untouched: cooling still rewrites hot ingots alone, one for one.</p>
     *
     * <p><b>The pair is a choice, not a stack.</b> {@link #HOT_INGOT_ZERO_COOLING} turns the same ingot into a solid cooled
     * ingot; the two differ in nothing but the form the heat leaves in, so one product stack cannot be both. They are each
     * other's rival in {@code MTEHatchProjectEBase#pe$rival}, which is where both the refusal and the greyed switch come
     * from.</p>
     *
     * <p><b>Only the pan-galactic hatch carries it</b>, for the reason the row above gives; a dark or red matter mask that
     * holds the bit has it clipped on load.</p>
     *
     * <p><b>What this row is not.</b> It is the switch and the declaration only: the rewrite itself belongs to the
     * settlement pass ({@code PeHotIngotConversion}), which asks the block through {@code pe$roleEnabled(HatchRole)} and
     * never touches the masks directly.</p>
     */
    HOT_INGOT_HEAT_TRANSFER("hot_ingot_heat_transfer", Target.OUTPUT_BUS, 15, true),
    /**
     * 32 (ordinal 31, i.e. the persisted bit) - the sub-quark hyper-quantized fixed-frequency emitter
     * (亚夸克超量子化定频发射器): publishes one beam of one fixed frequency into this world's frequency table.
     *
     * <p><b>Why a private family of its own.</b> No {@code HatchElement} exists for a beam hatch: the four beamline hosts
     * of GT:NH keep private lists and collect them with adders of their own ({@code MTETargetChamber.java:115-126},
     * {@code MTELINAC.java:215-236}, {@code MTESynchrotron.java:551-565}, {@code MTESourceChamber.java:176-184}), which is
     * the shape {@link Target} calls a private table - {@link Target#PRIVATE_QUANTUM_BEAM} carries {@code null} on
     * purpose.</p>
     *
     * <p><b>Only the pan-galactic hatch carries it</b> ({@link MTEHatchPanGalactic#pe$supportedRoles()}). A dark or red
     * matter mask that holds the bit has it clipped on load ({@code MTEHatchProjectEBase#pe$migrateRoles()}, :1028-1048),
     * exactly like row 30's, and the row keeps its ordinal for ever because that ordinal is the bit.</p>
     *
     * <p><b>What this row is not.</b> It is the switch, the block's parameter set ({@code pe$beamEnergy()},
     * {@code pe$beamFocus()}, {@code pe$beamPhotonMode()}, {@code pe$beamFrequency()}) and the port skeleton
     * ({@link MTEHatchQuantumEmitterPort}); the beam itself belongs to the stage that fills that port. The parameter is
     * gated by {@link #QUANTUM_BEAM_OBSERVER} only in the sense that both sides count: two emitters on one frequency
     * decohere the band ({@link PeQuantumBeamRegistry#usable}).</p>
     */
    QUANTUM_BEAM_EMITTER("quantum_beam_emitter", Target.PRIVATE_QUANTUM_BEAM, 15, true),
    /**
     * 33 (ordinal 32, i.e. the persisted bit) - the sub-quark anti-quantized fixed-frequency observer
     * (亚夸克反量子化定频观测器): reads the beam of its own frequency back out of this world's frequency table.
     *
     * <p><b>The other half of one pair.</b> A frequency is meaningful with one emitter and one observer on it, so both
     * rows share {@link Target#PRIVATE_QUANTUM_BEAM}, the same two parameters' worth of block state and the same rule -
     * see {@link PeQuantumBeamRegistry} for the duplication rule and {@link #QUANTUM_BEAM_EMITTER} for why the family is
     * private and which block carries it.</p>
     */
    QUANTUM_BEAM_OBSERVER("quantum_beam_observer", Target.PRIVATE_QUANTUM_BEAM, 15, true),
    /**
     * 34 (ordinal 33, i.e. the persisted bit) - the dark matter petrochemical module
     * (极限石化热蒸脱硫优化结构): while it is switched on, this machine's distillation tower recipes are replaced
     * <b>as a whole</b> by this module's six rows (five on oil plus one wood row: any {@code logWood} log in,
     * {@code ceil(logs * 5 / 16)} ticks, seventeen fluids and charcoal dust out, <b>no</b> lubricant), and no other
     * distillation tower recipe runs on it.
     *
     * <p><b>What the row changes and where it is read.</b> Nothing about this block: the switch is read by exactly two
     * places, {@code PePetrochemical.mode(IVoidable)} (arbitration, one answer per machine) and the injection on
     * {@code ProcessingLogic#findRecipeMatches} ({@code PeGtPetrochemicalTakeoverMixin}), which hands GregTech's own
     * search the module's private {@code RecipeMap} instead of {@code RecipeMaps.distillationTowerRecipes}. Every other
     * distillation tower recipe is therefore not "hidden" from the machine but never searched for it.</p>
     *
     * <p><b>Why a private {@code RecipeMap} instead of rows on the tower's table.</b> The tower's map is
     * {@code maxIO(2, 1, 1, 11)} ({@code RecipeMaps.java:854-856}) - eleven fluid outputs - while this module's rows
     * carry six, fifteen, sixteen or seventeen (every oil row's last fluid is the lubricant, derived from the input
     * amount rather than listed; the wood row lists all seventeen and adds none); and "only these six run here" cannot
     * be expressed by adding rows to a table that still holds the natives.</p>
     *
     * <p><b>Why {@link Target#OUTPUT_BUS}.</b> The row owns no hatch family of any structure: what it changes is the
     * host's recipe search, and the block reaches that host the way every module row of this line does - an output bus
     * slot ({@code HatchRoles.pe$attachUnchecked} :213-226 puts a block carrying any {@code OUTPUT_BUS} row into
     * {@code mOutputBusses}, which is the list {@code PePetrochemical.mode} scans). No new whitelist entry is created by
     * this row, and no port: {@code MTEHatchProjectEBase#pe$ensurePorts} has no case for it on purpose.</p>
     *
     * <p><b>One of three, and only the highest one counts.</b> The arbitration is celestial &gt; red matter &gt; dark
     * matter and it lives in one place ({@code PePetrochemical.arbitrate}), so a structure carrying two of the three
     * blocks runs exactly one table. There is no rival switch and no refusal: a module row that loses the arbitration
     * simply does not apply.</p>
     *
     * <p><b>Only the dark matter block carries it</b> ({@code MTEHatchDarkMatterSuper.pe$supportedRoles()}). A bit for
     * this ordinal on another block of the line is clipped on load
     * ({@code MTEHatchProjectEBase#pe$migrateRoles()}) instead of being honoured - the same rule rows 30-32 follow.</p>
     */
    PETROCHEM_DARK_MATTER("petrochem_dark_matter", Target.OUTPUT_BUS, 16, true),
    /**
     * 35 (ordinal 34) - the red matter petrochemical module (全局最优蒸馏与整流石化模块): the same takeover as row 34,
     * with its own six rows - the five oil rows carry <b>fifteen or sixteen</b> fluid products each and the wood row
     * seventeen (no lubricant).
     *
     * <p>Everything rows 34 says about the shape applies unchanged - private {@code RecipeMap}, no port, no whitelist
     * entry, {@link Target#OUTPUT_BUS}, one answer per machine - and only the table differs. The one asymmetry worth
     * naming: this module's oil rows are the only ones in the family whose product count is not constant (row 1
     * carries fifteen fluids, the other four sixteen, the wood row seventeen), because its first row has no naphthenic
     * acid and the wood row has no lubricant. That is why the private map is built with {@code maxIO(..., 17)} for all
     * three modules rather than per table.</p>
     *
     * <p><b>Only the red matter block carries it</b> ({@code MTEHatchRedMatterUltimate.pe$supportedRoles()}).</p>
     */
    PETROCHEM_RED_MATTER("petrochem_red_matter", Target.OUTPUT_BUS, 16, true),
    /**
     * 36 (ordinal 35) - the pan-galactic petrochemical module (中国石油化工集团): the same takeover again, with the
     * widest of the three oil tables - <b>sixteen fluid products (fifteen + the lubricant) and two item products on
     * every oil row</b> - and the family's widest row overall, the wood row's <b>seventeen</b> fluids without any
     * lubricant.
     *
     * <p>Its rows are also the reason the private maps carry {@code maxIO(2, 2, 1, 17)} instead of the tower's
     * {@code (2, 1, 1, 11)}: sixteen fluid outputs do not fit the tower's map at all and the wood row's seventeen even
     * less, and {@code DistillationTowerFrontend} - which the tower's map uses - indexes its slot overlay array up to
     * eleven ({@code RecipeMaps.java:857-870}), so a seventeen slot table has to stay on the default frontend (the
     * {@code LargeNEIFrontend} it uses lays those seventeen slots out as 3 columns x 6 rows on a 136px background).</p>
     *
     * <p><b>Only the pan-galactic block carries it</b> ({@code MTEHatchPanGalactic.pe$supportedRoles()}), and it wins
     * the arbitration of {@code PePetrochemical.arbitrate} over the other two.</p>
     */
    PETROCHEM_PAN_GALACTIC("petrochem_pan_galactic", Target.OUTPUT_BUS, 16, true),
    /**
     * 37 (ordinal 36) - the dark matter reactor module: IC2 nuclear control. While it is on and its block stands next to
     * an IC2 reactor, the reactor is regulated: at 100% of its heat capacity the explosion is intercepted and the reactor
     * is stopped at once, and it only runs again once its heat has fallen to the restart temperature this block stores
     * ({@code MTEHatchProjectEBase#NBT_REACTOR_THRESHOLD} - a percentage of the hull's own heat capacity, 10..90%, default
     * 50%, i.e. the point the reactor is <em>resumed at</em>, never the point it trips at). The block's overclock mode is
     * the alternative: the heat is pinned at 0 and the EU output is multiplied by the average remaining durability of every
     * fuel rod in the reactor.
     *
     * <p>Carried by the dark matter block alone ({@code MTEHatchDarkMatterSuper.pe$supportedRoles()}). The row has no GT
     * target and never reaches a GT list: see {@link Target#PRIVATE_IC2_REACTOR} for what "detached" means here.</p>
     */
    SELF_CONTROL_REACTOR("self_control_reactor", Target.PRIVATE_IC2_REACTOR, 17, true),
    /**
     * 38 (ordinal 37) - the red matter reactor module: MOX dream. The MOX twin of the row above, without its two
     * parameters: the reactor is held at 99% of its heat capacity, i.e. at the highest output a MOX reactor gives without
     * melting, and it never stops on its own - the cooling keeps it alive.
     *
     * <p>Carried by the red matter block alone ({@code MTEHatchRedMatterUltimate.pe$supportedRoles()}).</p>
     */
    MOX_REACTOR_DREAM("mox_reactor_dream", Target.PRIVATE_IC2_REACTOR, 17, true),
    /**
     * 39 (ordinal 38) - the pan-galactic reactor module: phonon circulation. The heat ceiling is removed entirely, and
     * every fuel rod of the reactor loses durability with a 50% chance per reactor cycle - the unbounded twin of the
     * heat lock above, carried by the widest block of the line.
     *
     * <p>Carried by the pan-galactic block alone ({@code MTEHatchPanGalactic.pe$supportedRoles()}).</p>
     */
    PHONON_CIRCULATION("phonon_circulation", Target.PRIVATE_IC2_REACTOR, 17, true),
    /**
     * 40 (ordinal 39) - the dark matter BloodMagic module: blood tide. While the row is on and its block stands next to a
     * BloodMagic altar, the altar's input and output limits are removed and it may move int32-magnitude life essence per
     * tick instead of the stock tank-sized amount.
     *
     * <p>Carried by the dark matter block alone ({@code MTEHatchDarkMatterSuper.pe$supportedRoles()}). The row has no GT
     * target and never reaches a GT list: see {@link Target#PRIVATE_BLOOD_ALTAR} for what "detached" means here.</p>
     */
    BLOOD_TIDE_DARK_MATTER("blood_tide_dark_matter", Target.PRIVATE_BLOOD_ALTAR, 18, true),
    /**
     * 41 (ordinal 40) - the red matter BloodMagic module: altar overclock. The altar's capacity and its owner's soul
     * network are both widened to int32, and every rune adds 64 to the capacity it feeds.
     *
     * <p>Carried by the red matter block alone ({@code MTEHatchRedMatterUltimate.pe$supportedRoles()}), and the row that
     * owns the block's BloodMagic input slots ({@code MTEHatchBloodInputPort}).</p>
     */
    ALTAR_OVERCLOCK_RED_MATTER("altar_overclock_red_matter", Target.PRIVATE_BLOOD_ALTAR, 18, true),
    /**
     * 42 (ordinal 41) - the pan-galactic BloodMagic module: the Amonk heart. Capacity and life essence are locked at
     * int32, every rune adds 127 instead of 64, and the altar's item inputs are read from this block's pattern slots.
     *
     * <p>Carried by the pan-galactic block alone ({@code MTEHatchPanGalactic.pe$supportedRoles()}), and the row that owns
     * the block's BloodMagic pattern slots ({@code MTEHatchBloodPatternPort}).</p>
     */
    AMONK_HEART_PAN_GALACTIC("amonk_heart_pan_galactic", Target.PRIVATE_BLOOD_ALTAR, 18, true),
    /**
     * 43 (ordinal 42) - the pan-galactic BloodMagic module: star crushing. The falling-tower ritual emits its expected
     * products into this block's ME output instead of summoning a meteor.
     *
     * <p>Carried by the pan-galactic block alone ({@code MTEHatchPanGalactic.pe$supportedRoles()}), and the only row of
     * the line whose host is a BloodMagic <b>ritual</b> rather than an altar: see {@link Target#PRIVATE_RITUAL_STONE}.</p>
     */
    STAR_CRUSHING_PAN_GALACTIC("star_crushing_pan_galactic", Target.PRIVATE_RITUAL_STONE, 18, true),
    /**
     * 44 to 51 (ordinals 43 to 50) - the Botania family: eight rows, <b>all eight live</b> - the three mana modules 44
     * ({@link #MANA_VACUUM_DARK}), 45 ({@link #ENDOFLAME_ARRAY_RED}) and 46 ({@link #CELESTIAL_MANA_OVERFLOW}), the two
     * alchemy chambers 47 ({@link #SAGE_ALCHEMY_RED}) and 48 ({@link #SOLAR_TRANSMUTE_CELESTIAL}), the nightmare 49
     * ({@link #GAIA_NIGHTMARE}), plus 50 ({@link #PURE_DAISY_FIELD}) and 51 ({@link #VIOLENT_MOON}): {@code implemented}
     * is {@code true} on all eight, the block that carries each of them names it in {@code pe$supportedRoles()} and they
     * are switched from the panel like any other row.
     *
     * <p>All eight carry {@link Target#PRIVATE_BOTANIA}, a private table of their own, and the family is new rather than
     * one of the existing private tables on purpose - see {@link Target#PRIVATE_BOTANIA} for what a reuse would switch on
     * by default. No row of this family needs a {@code HatchElement}: the block creates every port lazily and drives it
     * itself - {@code MTEHatchGaiaNightmarePort} for row 49, {@code MTEHatchDaisyFieldPort} for row 50,
     * {@code MTEHatchViolentMoonPort} for row 51, {@code MTEHatchAlchemyPatternPort} for the one or two ghost pattern
     * areas of rows 47 and 48, and {@code MTEHatchBotaniaManaPort} for the two inventories of row 45 - so none of them
     * ever enters a GT list. Row 49 is the celestial block's alone ({@code MTEHatchPanGalactic.pe$supportedRoles()}): one
     * katar slot and nine input slots, and nothing at all happens while that slot holds no red matter katar.</p>
     */
    MANA_VACUUM_DARK("mana_vacuum_dark", Target.PRIVATE_BOTANIA, 17, true),
    ENDOFLAME_ARRAY_RED("endoflame_array_red", Target.PRIVATE_BOTANIA, 17, true),
    CELESTIAL_MANA_OVERFLOW("celestial_mana_overflow", Target.PRIVATE_BOTANIA, 17, true),
    SAGE_ALCHEMY_RED("sage_alchemy_red", Target.PRIVATE_BOTANIA, 17, true),
    SOLAR_TRANSMUTE_CELESTIAL("solar_transmute_celestial", Target.PRIVATE_BOTANIA, 17, true),
    GAIA_NIGHTMARE("gaia_nightmare", Target.PRIVATE_BOTANIA, 17, true),
    PURE_DAISY_FIELD("pure_daisy_field", Target.PRIVATE_BOTANIA, 17, true),
    VIOLENT_MOON("violent_moon", Target.PRIVATE_BOTANIA, 17, true),
    /**
     * 52 - Azanor's aura core, the <b>arcane workbench</b> half: the machine reads
     * {@code thaumcraft.api.crafting.IArcaneRecipe} rows out of the crafting table and pays the vis one craft costs,
     * aspect by aspect, out of a casting wand.
     *
     * <p><b>Its own port, bridge and page.</b> {@code MTEHatchThaumcraftArcanePort} owns the areas,
     * {@code PeAuraCoreArcane} is the logic behind them, and the window that drives it is
     * {@code Constants.PEGT_ARCANE_GUI} ({@code 0x4710}, {@code Constants.java:140}). The seam under all three is
     * {@link PeThaumcraftRecipes#pe$arcane()} for the table and {@link PeThaumcraftLink} for the block, the wand and the
     * aspect costs.</p>
     *
     * <p><b>Carried by all three blocks of the line</b>, each answering its own area count through
     * {@code pe$arcaneAreas()}: the dark matter block names this row alone ({@code MTEHatchDarkMatterSuper.java:131}),
     * the red matter and pan-galactic blocks name it beside the crucible row
     * ({@code MTEHatchRedMatterUltimate.java:148-149}, {@code MTEHatchPanGalactic.java:187-188}). The pan-galactic tier
     * runs the power slot on a jarred node instead of a wand ({@code pe$arcaneUsesNode()}), where vis is not paid at
     * all. The family is private, so the port is created and driven by the block itself and never enters a GT list.</p>
     */
    AURA_CORE_ARCANE("aura_core_arcane", Target.PRIVATE_THAUMCRAFT, 18, true),
    /**
     * 53 - Azanor's aura core, the <b>crucible</b> half: the machine boils the aspects one
     * {@code thaumcraft.api.crafting.CrucibleRecipe} costs and requires its catalyst, the mod's own
     * atmosphere-and-catalyst check.
     *
     * <p><b>Same landing as row 52.</b> {@code MTEHatchThaumcraftCruciblePort} owns the areas and
     * {@code PeAuraCoreCrucible} the logic behind them; the window is {@code Constants.PEGT_CRUCIBLE_GUI}
     * ({@code 0x4711}, {@code Constants.java:145}). The red matter and pan-galactic blocks carry this row
     * ({@code MTEHatchRedMatterUltimate.java:148-149}, {@code MTEHatchPanGalactic.java:187-188}); the dark matter block
     * carries only the arcane row and answers {@code 0} areas here ({@code MTEHatchDarkMatterSuper.java:130}).</p>
     */
    AURA_CORE_CRUCIBLE("aura_core_crucible", Target.PRIVATE_THAUMCRAFT, 18, true),
    /**
     * 54 - the celestial infusion matrix: the machine reads the mod's <b>infusion</b> table - the centre item, the exact
     * components drawn around it, the aspects they cost and the instability the recipe declared - through
     * {@link PeThaumcraftRecipes#pe$infusion()} and {@code PeThaumcraftRecipes.pe$infusionFor(ItemStack)}.
     *
     * <p><b>Carried by the pan-galactic block alone</b>, which is what the suffix says: no block below the celestial
     * tier answers this row, so it names a tier and not a family. The port is {@code MTEHatchInfusionMatrixPort} and the
     * page is {@code Constants.PEGT_INFUSION_GUI} ({@code 0x4712}, {@code Constants.java:152}). One push settles an
     * altar: the nine structure slots - the runic matrix, four arcane stone and four arcane stone bricks - then the two
     * absorption wells that feed the pedestal and stabiliser counters, then 135 flat ghost patterns over five pages. The
     * essentia is billed to the ME network through {@link PeEssentiaNetwork} - every aspect simulated before the output
     * is asked for, and nothing written before the commit - and the recipe row itself is
     * {@link PeThaumcraftRecipes.InfusionRow}: the centre, the components, the aspects, the instability and both output
     * shapes.</p>
     */
    INFUSION_MATRIX_CELESTIAL("infusion_matrix_celestial", Target.PRIVATE_THAUMCRAFT, 19, true),
    /**
     * 55 - the celestial node anchor: it draws essentia out of a Thaumic Energistics network, aspect by aspect, and
     * hands it to the matrix of row 54. The entire contact is {@link PeEssentiaNetwork} - pure reflection over
     * {@code thaumicenergistics.api.grid.IEssentiaGrid} sitting on AE2's fluid channel, because this build carries no
     * Thaumic Energistics dependency and must not grow one just to ask a network for essentia.
     *
     * <p><b>Pan-galactic tier only</b>, like row 54. The port is {@code MTEHatchNodeAnchorPort} and the page is
     * {@code Constants.PEGT_NODE_ANCHOR_GUI} ({@code 0x4713}, {@code Constants.java:157}). The row drives <b>one bound
     * node</b> - the binding role 56 keeps per block - through four switches that write effects instead of placing
     * Thaumcraft's own blocks: the stabilisation pair writes the node's {@code nodeLock} ({@code 1} plain, {@code 2}
     * advanced), the charged bit swaps the bound node for an energized one whose essentia is unlimited, refining refills
     * every primordial aspect once a second, and the view radius ({@code 0..32}) steers the hungry node's block eating.
     * An item dropped into the slot is destroyed for its aspects and raises the node's <i>ceiling</i>, never its current
     * amounts; the type list forces one of five node types and costs every cap a fifth of itself.</p>
     */
    NODE_ANCHOR_CELESTIAL("node_anchor_celestial", Target.PRIVATE_THAUMCRAFT, 19, true),
    /**
     * 56 - the celestial research table, the family's third and last row: the one that answers what a recipe still
     * needs researched and what aspects it will boil, before an infusion is attempted at all.
     *
     * <p><b>Appended behind rows 54 and 55 and carried by the pan-galactic block alone.</b> The port is
     * {@code MTEHatchHeavenlyResearchPort} and the page is {@code Constants.PEGT_RESEARCH_GUI} ({@code 0x4714},
     * {@code Constants.java:162}): nine real note slots in a 3x3 (one pure note back per note converted), paid for with the six
     * primordial aspects at ten apiece out of the bound node - all six read before anything is written, so one short
     * aspect refuses the whole settlement. This row is also where the per-block node binding lives - the wand click, the
     * four NBT keys and the ray - which row 55 asks for rather than keeps. Appending the row is the whole point of the
     * tail: ordinals are the save format and a row may only ever be added at the end.</p>
     */
    RESEARCH_TABLE_CELESTIAL("research_table_celestial", Target.PRIVATE_THAUMCRAFT, 19, true),
    /**
     * 57 - the PCB factory upgrade panel, carried by the red matter and the pan-galactic block.
     *
     * <p><b>What the row is.</b> A block that carries it can be used to buy the five structures of GregTech's PCB factory
     * ({@code MTEPCBFactory}) in materials instead of raising them: the sheet lives on the pane of this row
     * ({@code PEGTHatchClient}, pane 27), the transaction on the block ({@code PePcbState#install}), and the machine reads
     * the result on its own structure check ({@code PePcbGrants}). A row of this table is what the player sees and switches;
     * the grant itself is permanent block state, so switching the row off never takes a purchase away.</p>
     *
     * <p><b>Why {@link Target#OUTPUT_BUS} and no port.</b> The PCB factory collects its hatches through an
     * {@code atLeast} chain that ends in the output bus ({@code MTEPCBFactory.java:280}, {@code :305}), so that is the slot
     * this block takes - exactly the shape {@link #INFINITE_PARALLEL} has, which is also a row that adds a capability to
     * its host without owning a port of its own. Nothing is registered into the machine by the row itself: the grants are
     * read off the block, not off a port.</p>
     *
     * <p><b>Appended at the end for the reason every row is.</b> Ordinals are the save format ({@code HatchRole#bit}), so a
     * row may only ever be added here.</p>
     */
    PCB_FACTORY("pcb_factory", Target.OUTPUT_BUS, 20, true),
    /**
     * 58 - the red matter block's bee module, "Eden - Humming Swarm": the two gene slots, a breeding slot that also
     * takes the mutation block, the three-row swarm panel and the comb payout behind it. Carried by
     * {@code MTEHatchRedMatterUltimate} alone, and private - {@link Target#PRIVATE_BEE_WORLD} has no host, so nothing
     * here enters a GT list and the panel switch is the only way on. Appended because ordinals are the save format.
     */
    BEE_EDEN_RED("bee_eden_red", Target.PRIVATE_BEE_WORLD, 21, true),
    /**
     * 59 - the pan-galactic block's bee module, "Paradise - Humming Echo": the same two gene slots and swarm panel,
     * with no mutation block slot in its breeding row. Carried by {@code MTEHatchPanGalactic} alone, private like row 58
     * and for the same reason - no host, so no GT list and the panel switch is the only way on - and appended behind it
     * because ordinals are the save format.
     */
    BEE_PARADISE_PAN("bee_paradise_pan", Target.PRIVATE_BEE_WORLD, 21, true),
    /**
     * 60 - 连续统化（continuum mechanics）：把 GregTech 的阶梯系数按它采样的那条曲线取值，而不是取下一格。
     *
     * <p><b>这一行改的三处。</b>主机侧的三条系数都在 {@code OverclockCalculator} 里先整除、再取整：
     * 热折扣 {@code :327-330}（{@code (machineHeat - recipeHeat) / 900} 个 {@code x0.95}，即高炉词条
     * "炉温每超出配方要求 900K，EU 功率系数降低 5%"）、热超频 {@code :402}（{@code /1800} 个完美超频，即
     * "每超出配方要求 1800K 获得 1 个完美超频"）、常规超频 {@code :343/:389}（{@code floor(log4(供电/配方))} 个，
     * 余量直接丢掉）。连续统化把它们换成 {@code 0.95^(ΔK/900)}、{@code 4^(ΔK/1800)} 与小数位的 {@code log4}：
     * 三条曲线在各自的整数格点上与原式完全相同，只有格点之间那段原本被丢掉的空间被兑现——
     * 每 1K 折算成热折扣 <b>-0.0057%</b>、时长 <b>-0.0770%</b>（{@link PeContinuum#tooltipLine()}）。</p>
     *
     * <p><b>一行、三个档位，名字本身就是档位。</b>暗物质 <b>连续化</b>（只做第一条：热折扣）、红物质 <b>光滑化</b>
     * （前两条：再加分数热超频）、泛银河 <b>全纯解析化</b>（三条全做：再加分数常规超频，供电余量折算成速度）——三档是
     * 逐级加强的同一件事，所以档位读的是方块类而不是存档字段（{@link PeContinuum#gradeOf}），与 {@code PeBigParallel#rank}
     * 的并行上限同一套规则：面板标题本身就写着这一档叫什么、连续到哪一层
     * （{@code pe.gt.hatch.role.<block>.continuum_mechanics}）。</p>
     *
     * <p><b>为什么是 {@link Target#OUTPUT_BUS} 且没有 port。</b>它与 {@link #INFINITE_PARALLEL}、
     * {@link #SPECTRAL_DECOMPOSITION} 同形：这一行加给主机的是一种"算法怎么算"，没有任何 GT 结构列表要收纳它的端口，
     * 生效与否由 {@code PeCelestialModules/PeBigParallel.moduleHost} 从主机的仓室列表里反查到方块、再读这一位开关。</p>
     *
     * <p><b>追加在末尾的理由与每一行相同。</b>ordinal 就是存档格式（{@link #bit}），所以行只能往后加。角色位是一个
     * {@code long}，本行是第 60 行，还剩 4 位余量。</p>
     */
    CONTINUUM_MECHANICS("continuum_mechanics", Target.OUTPUT_BUS, 22, true),
    /**
     * 61 - <b>人造生物圈</b>：红物质仓（{@code MTEHatchRedMatterUltimate}）的细菌培养缸模块。面板上一个真实物品槽，
     * 放进去的是巴特工坊放射材料表里的一种材料（铋杆 83Sv、原版 198 秒之类），方块把该材料的 {@code recipeSievert}
     * 恒定供给宿主：<b>不消耗、不衰减、不按量折算</b>。宿主侧只经 {@link PeBioVatModule#pe$bioVatMode} /
     * {@link PeBioVatModule#pe$bioVatSievert} 读到它，读不到这一行、这一位开关或槽里的东西时答案是
     * {@link PeBioVatMode#NONE}。
     *
     * <p><b>为什么只能追加在末尾。</b>{@link #ordinal()} 就是存档里角色开关的持久位（类注释、{@link #bit()}）：插在
     * {@link #CONTINUUM_MECHANICS} 之前会把它的位从 59 挤到 60，让每一个已经开着这一行的方块读档后开着另一行。本行
     * 是第 62 行（0 基 ordinal 60），位 {@code 1L << 60}，下方 0..59 一个都没动——这就是"老存档不会错位"的全部内容。
     * 角色位是一个 {@code long}，追加两行后还剩 2 位余量。</p>
     *
     * <p><b>为什么是 {@link Target#OUTPUT_BUS} 且没有 port。</b>本行不要任何 GT 舱位家族：它不拥有自己的 GT 库存，
     * 槽是方块私有的（见 {@code MTEHatchProjectEBase#pe$moveBiosphereItem}），供给是"这个方块告诉宿主多少 Sv"。
     * {@code OUTPUT_BUS} 是唯一必须的副作用——{@code HatchRoles.pe$attach} 会因此把这个方块写进主机的
     * {@code mOutputBusses}，而宿主侧的注入（{@code PeBioVatHost}，另一路）正是靠遍历该列表找到模块方块、再问它
     * {@link PeBioVatMode}。所以这一行既不给主机加白名单条目，也不注册任何端口。</p>
     *
     * <p><b>与 {@link #HEAVEN_PLAN_PAN} 的仲裁。</b>两条行可以同时出现在一个结构里（两个方块各带一行），谁赢由
     * {@link PeBioVatMode#strongest} 定：天界压过生物圈，{@code NONE} 输给两者。仲裁只有那一个地方，本行不参与。</p>
     */
    BIOSPHERE_RED("biosphere_red", Target.OUTPUT_BUS, 23, true),
    /**
     * 62 - <b>天国计划</b>：天界仓（{@code MTEHatchPanGalactic}）的细菌培养缸模块。面板上四个<b>幽灵</b>培养皿槽：
     * 最少一格有东西才启用、最多四格，槽里只记"虚拟标本"（存 NBT，从不消耗玩家物品、也不进 GT 的任何抽取面），
     * 宿主拿到的 {@link PeBioVatModule#pe$bioVatCultures} 是最多四枚培养皿栈的<b>副本数组</b>（空格为 {@code null}）。
     *
     * <p><b>为什么只能追加在末尾。</b>理由与 {@link #BIOSPHERE_RED} 逐字相同：{@link #ordinal()} 是持久位，本行是第
     * 62 行（0 基 ordinal 61 = {@code 1L << 61}），追加在 {@link #BIOSPHERE_RED} 之后，0..59 的位序一位不动。</p>
     *
     * <p><b>为什么是 {@link Target#OUTPUT_BUS}。</b>与上一行同一个理由，也是同一个机制：本行没有 GT 家族、没有端口，
     * 只需要让 {@code HatchRoles.pe$attach} 把这个方块放进主机的 {@code mOutputBusses}，宿主侧才找得到它。两行因此
     * 结构上完全对称，差别只在"供多少 Sv"还是"报几枚培养皿"。</p>
     *
     * <p><b>为什么它压过 {@link #BIOSPHERE_RED}。</b>见 {@link PeBioVatMode#strongest}：一个结构里同时有两个模块时，
     * 培养皿那一路（不产放射、按配方比 {@code mSpecialItems}）是更具体的答案，放射那一路只是补一个 Sv 数。</p>
     */
    HEAVEN_PLAN_PAN("heaven_plan_pan", Target.OUTPUT_BUS, 23, true),
    /**
     * 63 - <b>地脉保护单元 / 压射反应仓 / 龙脉分析仪</b>：三块仓室共用的<b>一个</b>角色，三档，数值由方块回答
     * （{@code MTEHatchProjectEBase#pe$oilFieldTier()}）——写法与角色 15（集气仓三档）、角色 8（维护仓三档）同一套。
     *
     * <p><b>它改的是 GT 的地下油田（虚拟油田），不是方块。</b>护脉的那一半是这个方块每秒钟往
     * {@link PeOilFieldGuard} 的登记表里写一次"这几格归我"，抽取入口
     * （{@code PeGtUndergroundOilMixin}）看到登记就只出油、不扣存量；结算的那一半是每 30 秒消耗一份耗材、把作用范围内
     * 每一格按当前值抬一个百分比，上限是<b>该流体配置最大值</b>的 1 / 3 / 10 倍（示数 750 的流体即 750 / 2250 / 7500）。天界档另外接管一台油机的抽取（{@code PeGtOilDrillFieldMixin}），把它换成那处 5x5 大区域并在**多种流体之间轮转**，
     * 也就是"一台油机把 25 个油田（一个油田 = 一个大区域 = 8x8 区块）里的每一种油都抽走"。</p>
     *
     * <p><b>为什么只能追加在末尾，而且只能是一行。</b>{@link #ordinal()} 是存档里角色开关的持久位
     * （{@link #bit()}）：本行是第 63 行（0 基 ordinal 62 = {@code 1L << 62}），追加在 {@link #HEAVEN_PLAN_PAN} 之后，
     * 0..61 的位序一位都没动。角色位是一个 {@code long}，<b>本行之后只剩 1 位余量</b>——三个功能因此共用一个角色，
     * 由档位参数区分，而不是各占一行：三行会直接把表撑到 65 行、让 {@code 1L << 64} 回绕成 1，把所有高位存档读坏。</p>
     *
     * <p><b>为什么是私族 {@link Target#PRIVATE_OIL_FIELD} 且没有 port。</b>本行的宿主不是任何一台 GT 机器：它管的是
     * GT 的区块数据表，油机在不在、是不是同一台、甚至有没有油机，都不影响它工作。所以
     * {@code HatchRoles.pe$registerPort} 走它的 do-nothing {@code default} 分支，
     * {@code HatchRoles.pe$whitelistFor} 因为 {@link #element()} 为 {@code null} 跳过它，方块也因此可以单独摆着用——
     * 与蜜蜂两行同一个形状。开关是面板上这一行自己的位，不靠结构检查写入。</p>
     */
    OIL_FIELD_GUARD("oil_field_guard", Target.PRIVATE_OIL_FIELD, 24, true),
    /**
     * 64 - <b>无线发送总线</b>：暗物质仓（{@code MTEHatchDarkMatterSuper}）的物品输出行。本行把那一档「ME 输出」的职责整个换
     * 掉：不再从 ME 网络取货，而是让主机把产物送进本方块自己的 121 格缓存，再由玩家绑定过的坐标无线投递出去（没绑定就等玩家
     * 手动取）。缓存量 121 格与人工输入行（11x11）同一量级，见 {@link #MANUAL_FLUID_INPUT}。
     *
     * <p><b>端口与 GT 列表。</b>端口是 {@code MTEHatchWirelessSendPort}（{@code extends MTEHatchOutputBus}，121 格），由
     * {@code HatchRoles.pe$registerPort} 的 {@code OUTPUT_BUS} 分支写进主机的 {@code mOutputBusses}。本行自己也是
     * {@link Target#OUTPUT_BUS}，所以它还额外承担一件事：{@code HatchRoles.pe$attach} 的"本方块是不是主机的输出总线"判定读
     * 的就是"有没有 {@code OUTPUT_BUS} 族的行注册着"（{@code HatchRoles.java} 里那道 {@code outputModule} 循环），暗物质仓去
     * 掉角色 4 之后，{@code mOutputBusses} 之所以还能收进本方块，靠的正是本行（或角色 19/60 那两行）注册着。</p>
     *
     * <p><b>为什么只能追加在末尾。</b>{@link #ordinal()} 就是存档里角色开关的持久位（{@link #word()}、{@link #bit()}）：本行
     * 是第 64 行（0 基 ordinal 63），追加在 {@link #OIL_FIELD_GUARD} 之后，0..62 的位序一位都没动。角色位已从单个 {@code long}
     * 扩成 {@link #words()} 个字的 {@code long[]}，本行因此是<b>第二个字的第 0 位</b>，不再有"余量"这个概念——但追加的纪律
     * 不变，插在中间照样让后面每一行错位。</p>
     */
    WIRELESS_SEND_BUS("wireless_send_bus", Target.OUTPUT_BUS, 25, true),
    /**
     * 65 - <b>人工输入仓</b>：暗物质仓的流体人工输入行。玩家自己往里灌的 25 个流体罐，每罐 12,800,000 mB（与 GT 的
     * {@code MTEHatchMultiInput} 同一套罐语义），不接 ME、不接自动输入。
     *
     * <p><b>端口与 GT 列表。</b>端口是 {@code MTEHatchManualFluidInputPort}（{@code extends MTEHatchMultiInput}，且必须是这个类：
     * {@code MTEMultiBlockBase.getStoredFluidsForColor}（{@code :1700-1725}）是三分支 {@code instanceof} 阶梯，只有
     * {@code MTEHatchMultiInput} 会逐罐读取，其它类只读单罐），由 {@code HatchRoles.pe$registerPort} 的 {@code INPUT_HATCH}
     * 分支写进主机的 {@code mInputHatches}——本方块只有一个父类名额且已给 {@code MTEHatchOutputBus}，所以流体输入
     * 必须靠端口进那个列表，这正是角色 5 的既有做法（{@link #ME_OUTPUT_HATCH}）。</p>
     *
     * <p><b>为什么只能追加在末尾。</b>同 {@link #WIRELESS_SEND_BUS}：本行是第 65 行（0 基 ordinal 64），落在第二个字的第 1
     * 位，追加在 {@link #WIRELESS_SEND_BUS} 之后，0..63 一位不动。</p>
     */
    MANUAL_FLUID_INPUT("manual_fluid_input", Target.INPUT_HATCH, 25, true),
    /**
     * 66 - <b>人工发送仓</b>：暗物质仓的流体无线输出行。25 个流体罐、每罐 12,800,000 mB，把流体<b>无线发到</b>玩家绑定的坐标
     * 上的流体容器里（与 {@link #WIRELESS_SEND_BUS} <b>共用同一份绑定</b>：一个方块一个目标）。
     *
     * <p><b>端口与 GT 列表。</b>端口是 {@code MTEHatchWirelessSendHatchPort}（{@code extends MTEHatchOutput}，同样 25 罐），由
     * {@code HatchRoles.pe$registerPort} 的 {@code OUTPUT_HATCH} 分支写进主机的 {@code mOutputHatches}。</p>
     *
     * <p><b>为什么只能追加在末尾。</b>同 {@link #WIRELESS_SEND_BUS}：本行是第 66 行（0 基 ordinal 65），落在第二个字的第 2
     * 位，追加在 {@link #MANUAL_FLUID_INPUT} 之后——这也是表的末尾，之后再加行就进第二个字的第 3 位，不需要任何其他改动。</p>
     */
    WIRELESS_SEND_HATCH("wireless_send_hatch", Target.OUTPUT_HATCH, 25, true),
    NYAR_TOUCH_NET("nyar_touch_net", Target.PRIVATE_NYAR_NET, 26, true);

    /**
     * Which hatch family a role belongs to; drives both the host list and the structure whitelist.
     *
     * <p>Two kinds of family live here. A <b>standard</b> target names the GT {@link HatchElement} the
     * {@code HatchElementBuilder} of the host machine already uses, so a port of that family is collected by GT itself.
     * A <b>private table</b> has no {@code HatchElement} at all: those machines collect their hatches with an adder of
     * their own, and {@code HatchRoles.pe$registerPort} puts the port into that machine's own list by calling exactly
     * that adder, handed a tile view of the port. Such a target carries {@code null} on purpose - do not invent a
     * {@code HatchElement} for it.</p>
     */
    public enum Target {

        OUTPUT_BUS(HatchElement.OutputBus),
        ENERGY(HatchElement.Energy),
        OUTPUT_HATCH(HatchElement.OutputHatch),
        INPUT_BUS(HatchElement.InputBus),
        INPUT_HATCH(HatchElement.InputHatch),
        MUFFLER(HatchElement.Muffler),
        MAINTENANCE(HatchElement.Maintenance),

        // Private tables: no HatchElement exists for these families in GT. Every family with a port is wired in
        // HatchRoles.pe$registerPort (a host adder reached through a port tile view, or a per-host mixin where the adder is
        // private); HatchRoles.pe$whitelistFor skips every row here, because it is driven by element() and element() is null.
        // THAUMIC_ESSENTIA is the one family left on the do-nothing default case, and that row is retired (see row 6).
        PRIVATE_CATALYST(null),
        PRIVATE_BULK_CATALYST(null),
        PRIVATE_DATA_ORB(null),
        PRIVATE_DATA_ACCESS(null),
        PRIVATE_WATER(null),
        PRIVATE_AIR(null),
        PRIVATE_CLOUD(null),
        PRIVATE_NYAR_NET(null),
        /** Role 9: TecTech's own machine enum, never a GT table ({@code TTMultiblockBase.HatchElement.Uncertainty} :2030-2036). */
        TT_UNCERTAINTY(null),
        THAUMIC_ESSENTIA(null),
        /**
         * Roles 31 and 32: the quantum beam pair, one private table for both. No GT table exists and none may be invented
         * - the beamline hosts collect their hatches through private adders ({@code MTETargetChamber.java:115-126} and the
         * three siblings named on {@link #QUANTUM_BEAM_EMITTER}) - so this constant carries {@code null} like the nine
         * above it.
         */
        PRIVATE_QUANTUM_BEAM(null),
        /**
         * Roles 36, 37 and 38: the IC2 reactor trio, one private family for all three. No GT table exists and none may
         * be invented - the host is an IC2 reactor, not a GregTech machine: {@code HatchRoles.pe$registerPort} has no case
         * for this family and takes its do-nothing default, {@code HatchRoles.pe$whitelistFor} skips it because
         * {@link #element()} is null, and {@code pe$supportedRoles()} is therefore the only place the rows are named.
         *
         * <p><b>These three rows are detached, and that is a property of the family, not of a block.</b> A block carrying
         * one of them is used <em>on its own</em>, standing next to a reactor it is not structurally part of, so the GT
         * structure check - the only writer of the two role masks - never runs for it
         * ({@code MTEHatchProjectEBase#pe$detached}). They are switched on by default there instead, and the panel of the
         * block is the only switch they have.</p>
         */
        PRIVATE_IC2_REACTOR(null),
        /**
         * Roles 40, 41 and 42: the BloodMagic <b>altar</b> trio, one private family for all three. No GT table exists and
         * none may be invented - the host is a BloodMagic altar tile
         * ({@code WayofTime.alchemicalWizardry.common.tileEntity.TEAltar}), never a GregTech machine -
         * {@code HatchRoles.pe$registerPort} has no case for this family and takes its do-nothing default,
         * {@code HatchRoles.pe$whitelistFor} skips it because {@link #element()} is null, and
         * {@code pe$supportedRoles()} is the only place the rows are named.
         *
         * <p><b>These three rows are detached like the IC2 trio</b>, and for the same reason: the block stands next to an
         * altar it is not structurally part of, so the GT structure check never runs for it and never fills the role masks
         * ({@code MTEHatchProjectEBase#pe$detached}). They are switched on by default there instead, and the panel of the
         * block is the only switch they have.</p>
         */
        PRIVATE_BLOOD_ALTAR(null),
        /**
         * Role 43: the BloodMagic <b>ritual master stone</b> family, one row and one private table. Same two facts as
         * {@link #PRIVATE_BLOOD_ALTAR}: the host is a BloodMagic tile
         * ({@code WayofTime.alchemicalWizardry.common.rituals.RitualEffectSummonMeteor} is the ritual it drives) and never
         * a GregTech machine, so the row reaches no GT list and is switched on by the block itself.
         */
        PRIVATE_RITUAL_STONE(null),
        /**
         * Roles 44 to 51: the Botania <b>mana pool</b> family, one private table for all eight. No GT table exists and
         * none may be invented - the host is a Botania pool tile
         * ({@code vazkii.botania.common.block.tile.mana.TilePool}), never a GregTech machine -
         * {@code HatchRoles.pe$registerPort} has no case for this family and takes its do-nothing default,
         * {@code HatchRoles.pe$whitelistFor} skips it because {@link #element()} is null, and
         * {@code pe$supportedRoles()} is the only place the rows are named.
         *
         * <p><b>A family of its own, not a reuse of {@link #PRIVATE_BLOOD_ALTAR}, because "detached" is keyed by the
         * family constant.</b> {@code MTEHatchProjectEBase#pe$detached} lists its three families one by one
         * ({@code :1094-1095}), and {@code pe$detachedSeedMask} switches <em>every</em> detached row on by default
         * ({@code :1120-1121}). Reusing an existing private family would therefore make these eight rows
         * switched-on-by-default and structurally detached; this constant is named in neither place, so the switch these
         * rows answer to is the player's and nothing else.</p>
         *
         * <p><b>All eight are live rows, not placeholders.</b> Every one carries {@code implemented = true} and a port of
         * its own, created by the block itself because {@code HatchRoles} answers this family from its do-nothing
         * {@code default:} branch ({@code HatchRoles.java:692}): {@code MTEHatchBotaniaManaPort} for the inventories of
         * rows 44 to 46, {@code MTEHatchAlchemyPatternPort} for the ghost pattern areas of rows 47 and 48,
         * {@code MTEHatchGaiaNightmarePort} for row 49, {@code MTEHatchDaisyFieldPort} for row 50 and
         * {@code MTEHatchViolentMoonPort} for row 51. Each is driven by a bridge of its own (for example
         * {@code PeManaVacuum}, {@code PeEndoflameArray}, {@code PeAlchemyChambers}, {@code PeGaiaNightmare},
         * {@code PeViolentMoon}) and shows its own page and pane
         * ({@code Constants.PEGT_MANA_VACUUM_GUI} {@code 0x470A} to {@code Constants.PEGT_GAIA_GUI} {@code 0x470F},
         * {@code Constants.java:102-133}, plus the daisy and violent moon pages at {@code :88} and {@code :95}), so a row
         * here is a working part of a machine, never a switch that does nothing.</p>
         */
        PRIVATE_BOTANIA(null),
        /**
         * Roles 52 to 56: the Thaumcraft family - the <b>aura core</b> pair and the three celestial rows - one private
         * table for all five. No GT table exists and none
         * may be invented - the hosts are a Thaumcraft arcane workbench and a Thaumcraft crucible
         * ({@code BlockTable.java:80-81}, {@code BlockMetalDevice.java:375}), never a GregTech machine -
         * {@code HatchRoles.pe$registerPort} has no case for this family and takes its do-nothing default,
         * {@code HatchRoles.pe$whitelistFor} skips it because {@link #element()} is null, and
         * {@code pe$supportedRoles()} is the only place the rows are named.
         *
         * <p><b>A family of its own, not a reuse of {@link #PRIVATE_BOTANIA}, for the reason spelled out there:</b>
         * "detached" is keyed by the family constant, so a reuse would have switched both rows on by default and marked
         * them structurally detached. This constant is named in no {@code pe$detached} list, so the two rows are the
         * player's switch and nothing else - and they are <b>live</b> rows, not placeholders: each is named in the
         * {@code pe$supportedRoles()} of the blocks that carry it ({@code MTEHatchDarkMatterSuper.java:131} for the arcane
         * row, {@code MTEHatchRedMatterUltimate.java:148-149} and {@code MTEHatchPanGalactic.java:187-188} for both), and
         * each is driven by its own port ({@code MTEHatchThaumcraftArcanePort} /
         * {@code MTEHatchThaumcraftCruciblePort}, created by the block itself because {@code HatchRoles} answers this
         * family from its do-nothing {@code default:} branch, {@code HatchRoles.java:692}) and its own bridge
         * ({@code PeAuraCoreArcane} / {@code PeAuraCoreCrucible}), with a page and a pane of its own
         * ({@code Constants.PEGT_ARCANE_GUI} {@code 0x4710}, {@code Constants.PEGT_CRUCIBLE_GUI} {@code 0x4711}).</p>
         *
         * <p><b>Rows 54 to 56 joined the same table in wave 19</b> and are the <b>pan-galactic tier only</b>: no block
         * below the celestial one carries them, which is what the {@code _celestial} suffix says. They are the base
         * layer of a family whose ports, blocks and windows land later - the code behind them today is the two seams
         * {@code PeThaumcraftRecipes#pe$infusion()} and {@link PeEssentiaNetwork}, not a machine.</p>
         */
        PRIVATE_THAUMCRAFT(null),
        /**
         * Roles 58 and 59: the private bee family - the red matter block's Eden module and the pan-galactic block's
         * Paradise module, one private table for both. No GT table exists and none may be invented - the family has no
         * host machine at all, the ports live on the block that carries the row - so
         * {@code HatchRoles.pe$registerPort} answers it from its do-nothing {@code default:} branch,
         * {@code HatchRoles.pe$whitelistFor} skips it because {@link #element()} is null, and
         * {@code pe$supportedRoles()} is the only place the rows are named.
         *
         * <p><b>A family of its own, not a reuse of an existing private table, and named in no {@code pe$detached}
         * list</b> - for the reason {@link #PRIVATE_BOTANIA} spells out, "detached" is keyed by the family constant.
         * Both rows are therefore the player's switch in the panel, like the Thaumcraft pair.</p>
         */
        PRIVATE_BEE_WORLD(null),
        /**
         * Role 63: the <b>underground-oil guard</b> family - one row, three tiers, no host machine at all.
         *
         * <p>No GT table exists and none may be invented: what the row governs is {@code gregtech.common.UndergroundOil}'s
         * per-chunk data table, not a hatch list, so {@code HatchRoles.pe$registerPort} answers it from its do-nothing
         * {@code default} branch, {@code HatchRoles.pe$whitelistFor} skips it because {@link #element()} is {@code null},
         * and {@code pe$supportedRoles()} is the only place the row is named.</p>
         *
         * <p><b>A family of its own, not a reuse of {@link #PRIVATE_BEE_WORLD} or any other private table</b> - for the
         * reason {@link #PRIVATE_BOTANIA} spells out, "detached" is keyed by the family constant, and these rows must not
         * be switched on by the block itself: the guard spends dark matter, red matter or a Klein Star Omega, so the
         * player switches it on and nobody else.</p>
         */
        PRIVATE_OIL_FIELD(null);

        private final HatchElement element;

        Target(HatchElement element) {
            this.element = element;
        }

        /** The GT structure element of a standard family; {@code null} for a private table (see the constants above). */
        public HatchElement element() {
            return element;
        }

        /** Whether GT itself knows this family, i.e. whether {@link #element()} is a real {@code HatchElement}. */
        public boolean standard() {
            return element != null;
        }
    }

    /**
     * Placeholder rows carry the wave number as a literal: an enum's own static field cannot be referenced from enum
     * constant arguments (JLS 8.9.2, and a later declared field is an illegal forward reference by simple name).
     */
    private final String langKey;
    private final Target target;
    /** The wave this row is planned for; the number a placeholder page prints, never a promise about the code. */
    private final int wave;
    /**
     * Whether this build has code behind the row - the last argument of every constant above, written out one row at a
     * time on purpose (see the class doc). There is no aggregate "current wave": waves land row by row, and a derived
     * flag would light the neighbours of a row that just became real.
     */
    private final boolean implemented;

    HatchRole(String name, Target target, int wave, boolean implemented) {
        this.langKey = "pe.gt.hatch.role." + name;
        this.target = target;
        this.wave = wave;
        this.implemented = implemented;
    }

    public String langKey() {
        return langKey;
    }

    /** The suffix this row's keys end in: {@code pure_daisy_field} for {@code pe.gt.hatch.role.pure_daisy_field}. */
    public String suffix() {
        final String prefix = "pe.gt.hatch.role.";
        return langKey.startsWith(prefix) ? langKey.substring(prefix.length()) : langKey;
    }

    /**
     * <b>The name this row shows on a block of the given tier</b>, or its plain name when that block has no wording of
     * its own. {@code pe.gt.hatch.role.<block>.<suffix>} wins over {@link #langKey()} - the pure daisy field is the one
     * row that reads differently per tier today (白雏菊田 / 特大白雏菊田 / 白雏菊奇点), because the three blocks do not
     * count the same field: sixty flowers, three thousand, or exactly one.
     *
     * @param blockToken the block's tier token ({@code dark_matter}, {@code red_matter}, {@code pan_galactic}), or
     *                   {@code null}/empty when this side cannot see the block - the plain name answers that case.
     */
    public String displayName(String blockToken) {
        if (blockToken != null && !blockToken.isEmpty()) {
            final String tierKey = "pe.gt.hatch.role." + blockToken + "." + suffix();
            final String tiered = StatCollector.translateToLocal(tierKey);
            if (tiered != null && !tiered.isEmpty() && !tierKey.equals(tiered)) return tiered;
        }
        return StatCollector.translateToLocal(langKey);
    }

    public Target target() {
        return target;
    }

    /** Whether this build has code behind the row; a placeholder row is switchable and does nothing yet. */
    public boolean implemented() {
        return implemented;
    }

    /**
     * The wave this row is planned for: the number a placeholder page prints, or the wave a working row landed in.
     */
    public int wave() {
        return wave;
    }

    /**
     * <b>The word of the mask this row lives in</b>: {@code ordinal() >>> 6}, i.e. the index inside the {@code long[]} a
     * persisted mask is.
     *
     * <p><b>Why the mask is an array.</b> A row is one bit and {@link #ordinal()} is that bit's number, so 64 rows is the
     * hard ceiling of a single {@code long} - and rows 64, 65 and 66 landed in wave 25. A 65th row shifted inside a plain
     * {@code long} would answer {@code 1L << 64}, which Java reduces to {@code 1L << 0}: the new row would silently share
     * its bit with row 0, so switching one on would switch the other one on and a save would load that way too. The mask is
     * therefore {@link #words()} words wide and every reader indexes it through {@link #word()} + {@link #bit()}.</p>
     *
     * <p>{@link #bit()} is <em>relative to the word</em> and is only meaningful together with {@link #word()}, so nothing
     * may combine the bits of two rows without knowing their words - use {@link #has}, {@link #set} and {@link #clear}
     * instead of the raw pair.</p>
     */
    public int word() {
        return ordinal() >>> 6;
    }

    /**
     * The bit this row occupies <b>inside its word</b> ({@link #word()}), and in the GUI packet.
     *
     * <p>{@code 1L << (ordinal() & 63)}, not {@code 1L << ordinal()}: see {@link #word()} for why the shift must stay
     * inside the word. Rows below 64 are unaffected by the mask - {@code ordinal() & 63 == ordinal()} there - which is
     * exactly what keeps the 63 rows written before the widening at the bits they already had.</p>
     */
    public long bit() {
        return 1L << (ordinal() & 63);
    }

    /** <b>How many {@code long}s a mask over this table is</b>: 2 today, and it grows on its own with the table. */
    public static int words() {
        return (values().length + 63) >>> 6;
    }

    /** An empty mask of the current width; the initial value of both masks a block carries. */
    public static long[] newMask() {
        return new long[words()];
    }

    /**
     * A copy of {@code mask}, or an empty mask when there is none: the read-modify-write every switch performs, so the
     * candidate and the stored state never alias one array.
     */
    public static long[] copyMask(long[] mask) {
        final long[] copy = newMask();
        if (mask != null) System.arraycopy(mask, 0, copy, 0, Math.min(mask.length, copy.length));
        return copy;
    }

    /** Whether {@code role} is set in {@code mask}; the one test every reader of either mask uses. */
    public static boolean has(long[] mask, HatchRole role) {
        if (mask == null || role == null) return false;
        final int index = role.word();
        return index < mask.length && (mask[index] & role.bit()) != 0;
    }

    /** Sets {@code role} in {@code mask} in place. */
    public static void set(long[] mask, HatchRole role) {
        if (mask == null || role == null) return;
        final int index = role.word();
        if (index < mask.length) mask[index] |= role.bit();
    }

    /** ORs {@code from} into {@code into}, word by word, in place. */
    public static void orInto(long[] into, long[] from) {
        if (into == null || from == null) return;
        final int end = Math.min(into.length, from.length);
        for (int i = 0; i < end; i++) into[i] |= from[i];
    }

    /** Clears in {@code into} every row {@code from} holds, in place. */
    public static void andNotInto(long[] into, long[] from) {
        if (into == null || from == null) return;
        final int end = Math.min(into.length, from.length);
        for (int i = 0; i < end; i++) into[i] &= ~from[i];
    }

    /** Clears {@code role} in {@code mask} in place. */
    public static void clear(long[] mask, HatchRole role) {
        if (mask == null || role == null) return;
        final int index = role.word();
        if (index < mask.length) mask[index] &= ~role.bit();
    }

    /** Whether no row at all is set: the answer a freshly placed block carries ("not a hatch yet"). */
    public static boolean isEmpty(long[] mask) {
        if (mask == null) return true;
        for (long word : mask) {
            if (word != 0L) return false;
        }
        return true;
    }

    /** Whether two masks hold the same rows; an absent mask reads as an empty one. */
    public static boolean same(long[] left, long[] right) {
        for (int i = 0; i < words(); i++) {
            if (pe$word(left, i) != pe$word(right, i)) return false;
        }
        return true;
    }

    /** The {@code index}-th word of a mask, zero outside its length - what makes a short mask read as an empty one. */
    private static long pe$word(long[] mask, int index) {
        return mask == null || index >= mask.length ? 0L : mask[index];
    }

    /**
     * A mask as one hex number, <b>high word first and every word padded to 16 digits</b>, for the diagnostic lines that
     * print one. The padding is what makes the number unambiguous: without it a high word of {@code 3} would run into the
     * 16 digits below it and the reader could not tell which bit an odd-length string means.
     */
    public static String pe$hex(long[] mask) {
        final StringBuilder out = new StringBuilder("0x");
        for (int i = words() - 1; i >= 0; i--) {
            final String word = Long.toHexString(pe$word(mask, i));
            for (int pad = word.length(); pad < 16; pad++) out.append('0');
            out.append(word);
        }
        return out.toString();
    }

    // ---------------------------------------------------------------- the saved form of the two masks

    /**
     * Reads one of the two role masks back out of a save or a description packet, <b>one key per word</b>:
     * {@code key + "0"} is the low word (rows 0..63), {@code key + "1"} the next one, and a key that is not there is an
     * empty word - which is what a freshly placed block carries. The width is {@link #words()}, so this reader and
     * {@link #pe$writeMask} can never disagree about how many keys the pair uses.</p>
     *
     * <p><b>No legacy half, deliberately.</b> The {@code int} keys of the pre-widening builds ({@code peRegisteredRoles} /
     * {@code peActiveRoles}) and with them the whole "read the old narrow key" story are gone: this mod has never been
     * released, every test world is created fresh, so a save this build cannot read is a save nobody has. One key family,
     * written and read by this one codec.</p>
     *
     * <p><b>Not a config, not a network format.</b> Both callers hand in their own {@code NBTTagCompound}: the tile's save
     * and the description packet GT builds out of it ({@code MTEHatchProjectEBase#getDescriptionData}), which is how the two
     * masks reach the client. The GUI's open packet carries them as raw words instead ({@code PEGTHatchNetwork.OpenMessage},
     * widened there for the same reason).</p>
     */
    public static long[] pe$readMask(NBTTagCompound tag, String key) {
        final long[] mask = newMask();
        if (tag == null || key == null) return mask;
        for (int i = 0; i < mask.length; i++) {
            final String wordKey = key + i;
            if (tag.hasKey(wordKey)) mask[i] = tag.getLong(wordKey);
        }
        return mask;
    }

    /**
     * Writes one of the two role masks, one key per word over the full {@link #words()} width; {@link #pe$readMask} is the
     * reader and uses the same width. A zero word is written too, so "the player switched everything off" and "this key was
     * never written" stay distinguishable on disk.
     */
    public static void pe$writeMask(NBTTagCompound tag, String key, long[] mask) {
        if (tag == null || key == null) return;
        for (int i = 0; i < words(); i++) {
            tag.setLong(key + i, pe$word(mask, i));
        }
    }

    /** An unmodifiable {@link EnumSet} of the given roles, in ordinal (= GUI row) order; the per block sets use it. */
    public static Set<HatchRole> setOf(HatchRole... roles) {
        if (roles == null || roles.length == 0) return Collections.emptySet();
        final Set<HatchRole> set = EnumSet.noneOf(HatchRole.class);
        Collections.addAll(set, roles);
        return Collections.unmodifiableSet(set);
    }

    /** Null for an index this build does not know (a client of another version sent the packet). */
    public static HatchRole byIndex(int index) {
        final HatchRole[] all = values();
        return index < 0 || index >= all.length ? null : all[index];
    }
}
