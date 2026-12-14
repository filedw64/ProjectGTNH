package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import moze_intel.projecte.utils.ItemHelper;
import moze_intel.projecte.utils.NetworkEmcHelper;

/**
 * <b>The two bee nests of {@link MTEHatchProjectEBase}: {@link HatchRole#BEE_EDEN_RED} (Eden - Humming Swarm, the red
 * matter block) and {@link HatchRole#BEE_PARADISE_PAN} (Paradise - Humming Echo, the pan-galactic one).</b> Everything the
 * two rows share lives here - the ten or nine slots, the panel state, the per-second population step and the comb payout -
 * and the two subclasses only answer what really is different: the growth formula's side ({@code celestial}), the slot map
 * behind the 4th and 6th column, the pair-or-single rule of the 6th column, the mutation-block slot, the 10-second gate and
 * the price of a kill.
 *
 * <p><b>Which GT family, and why not {@code MTEHatch}.</b> {@code HatchRole.Target#PRIVATE_BEE_WORLD} has no host and no
 * {@code HatchElement}, so this port never enters a GT list and its family is irrelevant to any structure check. It extends
 * {@link MTEHatchInputBus} - the family {@link MTEHatchDaisyFieldPort}, {@link MTEHatchStarInputPort} and the other private
 * ports use - rather than the bare {@code MTEHatch}: {@code disableSort} is declared on the input bus
 * ({@code MTEHatchInputBus.java:57}) and nowhere above it, and turning sorting on would compact this block's bees into the
 * first slots, which is exactly what the absolute slot indices below may never see. The port is still an
 * {@code MTEHatch}, which is the only thing {@code HatchRoles.pe$attach} asks of a port.</p>
 *
 * <p><b>The port owns its inventory, the block drives it.</b> GregTech ticks a block's MTE and never a port, so the block's
 * {@code onPostTick} calls {@link #pe$tick(long)} (see {@code MTEHatchProjectEBase#onPostTick}), the block's
 * {@code saveNBTData} / {@code loadNBTData} carry the slots through {@code pe$saveSlots} / {@code pe$loadSlots} plus
 * {@link #pe$writeState} / {@link #pe$readState}, and the block's {@code onBlockDestroyed} drops the population this port's
 * coordinates own (D10). {@code getCircuitSlot()} answers the slot count and {@code isValidSlot} covers exactly the region:
 * the parent points the first at {@code getSlots(mTier)} ({@code MTEHatchInputBus.java:254-256}), which on a ten slot port
 * would turn a real slot into the ghost-circuit slot.</p>
 *
 * <p><b>Nothing here reads a genome itself.</b> Every Forestry question goes through {@link PeBeeLink}, which is the only
 * class under {@code integration.gt} allowed to import {@code forestry.*}: this file names chromosome ordinals as plain
 * ints ({@link #PE_ROW_CHROMOSOME}) and bee types as the two constants {@link PeBeeLink#PE_TYPE_DRONE} /
 * {@link PeBeeLink#PE_TYPE_PRINCESS}. The arithmetic of a population is {@link PeBeeSwarm}'s and the storage is
 * {@link PeBeeWorldData}'s; a save holds three species rows per block, append-only, and a fourth species is refused (D10).</p>
 *
 * <p><b>Every refusal answers a status code.</b> A press that cannot be honoured sets one of the
 * {@code PE_BEE_STATUS_*} codes below and changes nothing else - no slot is consumed, no EMC is charged, no bee is
 * conjured - so the panel can say why instead of looking dead. {@link #pe$statusCode()} is the one readout, and
 * {@link #PE_BEE_STATUS_OK} is what a press that went through leaves behind.</p>
 *
 * <p><b>Why {@code PeBeeLink.pe$present()} is a gate and not a crash.</b> A11: with Forestry absent the row still switches
 * on, still saves, and every action answers empty or refused, exactly like the Botania and Thaumcraft seams beside it.</p>
 */
public abstract class MTEHatchBeePort extends MTEHatchInputBus implements HatchPort {

    // ---------------------------------------------------------------- the frozen action codes

    /** Operation tab, {@code value} = the tab index {@code 0..}{@link #PE_TAB_COUNT}. */
    public static final byte PE_BEE_ACT_TAB = 11;
    /** One row's cycle (D8, D11), {@code value} = {@code (row << 3) | direction}, direction 0 next, 1 previous. */
    public static final byte PE_BEE_ACT_CYCLE = 3;
    /** Allele picker step, {@code value} = {@code (row << 16) | delta}, delta {@code -1} or {@code +1}. */
    public static final byte PE_BEE_ACT_ALLELE = 4;
    /** Bee type of the conjured output (D9), {@code value} = 0 drone, 1 princess. */
    public static final byte PE_BEE_ACT_BEETYPE = 6;
    /** Operation 1, gene purification of the bee in slot 0. */
    public static final byte PE_BEE_ACT_PURIFY = 1;
    /** Operation 2, writes the twelve allele picks into the bee in slot 1. */
    public static final byte PE_BEE_ACT_MODIFY_APPLY = 2;
    /** Operation 3 confirm: A and B are destroyed and the species row's choice lands in C (D7, D9, D11). */
    public static final byte PE_BEE_ACT_EQUIVALIZE = 5;
    /** Operation 4 "swarms evolve": copy the first bee of that column onto the second for 2^20 EMC (A9). */
    public static final byte PE_BEE_ACT_DUPLICATE = 7;
    /** Operation 4 "send to the world": move that column's bees into the population (A2). */
    public static final byte PE_BEE_ACT_SEND = 8;
    /** Toggle one species row's freeze, {@code value} = species row {@code 0..2} (A6). */
    public static final byte PE_BEE_ACT_FREEZE = 9;
    /** Red nest only: drop one species row and pay nothing, {@code value} = species row (A4). */
    public static final byte PE_BEE_ACT_EXTINCT = 10;
    /** Pan nest only: drop one species row and pay 2^20 x rate combs, {@code value} = species row (A4, D3). */
    public static final byte PE_BEE_ACT_MERCY = 13;
    /** Operation 6: kill, {@code 1024} combs per pair on the red nest, {@code 2^20} per single bee on the pan one (D3). */
    public static final byte PE_BEE_ACT_KILL_SIX = 12;
    /**
     * Pan nest only: step the cross-breed's result picker, {@code value} = delta {@code -1} or {@code +1} (D14).
     *
     * <p>Only the pan nest offers a choice: slot D is what makes the red nest's answer a fact rather than a preference,
     * so that nest draws one of its admissible candidates at random instead ({@code pe$onEquivalize}, state 6).</p>
     */
    public static final byte PE_BEE_ACT_CROSS = 14;

    // ---------------------------------------------------------------- the status codes

    /** Nothing has been refused and nothing has gone through: the panel shows no line. */
    public static final int PE_BEE_STATUS_IDLE = 0;
    /** The last press went through. */
    public static final int PE_BEE_STATUS_OK = 1;
    /** The row (or the block's master switch) is off; a switched-off row does nothing at all. */
    public static final int PE_BEE_STATUS_ROLE_OFF = 2;
    /** Forestry is not installed, so every action answers empty or refused (A11). */
    public static final int PE_BEE_STATUS_NO_FORESTRY = 3;
    /** The slot the action needs holds nothing. */
    public static final int PE_BEE_STATUS_EMPTY_SLOT = 4;
    /** The slot holds an item that is not a bee with a genome ({@code PeBeeLink#pe$isBee}). */
    public static final int PE_BEE_STATUS_NOT_A_BEE = 5;
    /** The two inputs have no entry in Forestry's mutation table (D7). */
    public static final int PE_BEE_STATUS_NO_MUTATION = 6;
    /** The mutation demands a resource the mutation-block slot does not hold (D7, A13). */
    public static final int PE_BEE_STATUS_MUTATION_BLOCK = 7;
    /** The output slot is occupied; nothing was consumed (D9). */
    public static final int PE_BEE_STATUS_OUTPUT_BUSY = 8;
    /** The genome could not be assembled into a bee item ({@code PeBeeLink#pe$buildBee} answered {@code null}). */
    public static final int PE_BEE_STATUS_BUILD_FAILED = 9;
    /** A selected state names an allele one of the two parents does not carry. */
    public static final int PE_BEE_STATUS_UNRESOLVED_ALLELE = 10;
    /** The owner UUID is unknown or the 2^20 EMC debit failed (A9). */
    public static final int PE_BEE_STATUS_NO_EMC = 11;
    /** The red nest's 10-second gate is still counting down (D4). */
    public static final int PE_BEE_STATUS_GATE = 12;
    /** All three population rows hold other species; a fourth is refused rather than queued (D10, A7). */
    public static final int PE_BEE_STATUS_POPULATION_FULL = 13;
    /** That species row of the population holds nothing. */
    public static final int PE_BEE_STATUS_EMPTY_ROW = 14;
    /** The red nest's kill needs a pair: both bees of column 6 must be there. */
    public static final int PE_BEE_STATUS_NEEDS_PAIR = 15;
    /** The action belongs to the other block (extinction is the red nest's, mercy the pan one's). */
    public static final int PE_BEE_STATUS_WRONG_VARIANT = 16;
    /** The registry lists no allele for the picker's chromosome. */
    public static final int PE_BEE_STATUS_NO_ALLELES = 17;
    /** The ME output refused a comb stack, so that second's payout stopped where it was. */
    public static final int PE_BEE_STATUS_OUTPUT_REFUSED = 18;
    /** A request that names no tab, row, delta or pick at all. */
    public static final int PE_BEE_STATUS_BAD_REQUEST = 19;
    /**
     * The registry lists no product for that species any more (a pack change removed the mod that defined it), so a kill or
     * a mercy of it has nothing to pay - and paying nothing is not paying (P3).
     */
    public static final int PE_BEE_STATUS_NO_PRODUCT = 20;
    /**
     * One second's payout used to stop at a stack-row cap with combs still owed, and that second's rest was void. Nothing
     * produces this code any more - {@code pe$payCombsSecond} commits the whole second in one exact deposit - but the
     * number stays at 21: a save stores the status code by index and the panel still names it.
     */
    public static final int PE_BEE_STATUS_PAYOUT_TRUNCATED = 21;
    /** Operation 1 could not make the genome pure: the seam refused it and wrote nothing, so the bee is unchanged. */
    public static final int PE_BEE_STATUS_NOT_PURE = 22;

    // ---------------------------------------------------------------- the state the panel reads

    /** The six operation tabs of the panel, {@code 0..5}. */
    public static final int PE_TAB_COUNT = 6;
    /** The six inheritance states a trait row cycles through (D8); the species row carries one more (D11). */
    public static final int PE_STATE_COUNT = 6;
    /** The panel's rows: row 0 is the species row, rows 1-12 the twelve traits (A12). */
    public static final int PE_ROW_COUNT = 13;
    /**
     * How many states one row cycles through: seven on the species row (D11), six on each of the twelve trait rows (D8).
     *
     * <p>D8's six states cannot say "let the two parents mutate into a new species", and that is one of the three answers
     * the player asked of this row ("inherit A / inherit B / cross-breed"), so row 0 carries a seventh. It is a
     * <b>seventh</b> and not a renumbering: row 0's first six states are the ones every trait row has and mean the same
     * thing here, so a save written before D11 keeps its selections. States 0-5 read a species one parent already carries
     * and never ask the mutation table; only state 6 does - see {@code pe$onEquivalize}.</p>
     */
    public static int pe$stateCount(int row) {
        return row == 0 ? PE_STATE_COUNT + 1 : PE_STATE_COUNT;
    }
    /** How many rows the modification tab's allele pickers have: the twelve traits, never the species. */
    public static final int PE_ALLELE_ROWS = 12;
    /** The species of the population rows one block holds (D10). */
    public static final int PE_SPECIES_ROWS = 3;
    /** Ticks in one second; the growth draw and the comb payout run on this period. */
    public static final int PE_TICKS_PER_SECOND = 20;
    /** The red nest's single global gate: ten seconds, covering operations 1, 2, 3, 4 and 6 (D4). */
    public static final int PE_GATE_TICKS = PE_TICKS_PER_SECOND * 10;
    /** 2^20 EMC, the price of one "swarms evolve" copy (A9). */
    public static final double PE_EMC_PRICE = 1048576.0D;
    /** The red nest's kill: 2^10 combs of each product entry per pair (D3). */
    public static final long PE_RED_KILL_COMBS = 1024L;
    /**
     * The most candidates one parent pair may offer (D14), and therefore the bound on both the stored choice and the
     * candidate list the snapshot carries: a length-prefixed list on the wire is only safe to read because there is a
     * fixed maximum to clamp it to, and no pack registers this many results for one pair.
     */
    public static final int PE_CROSS_MAX = 16;

    /** {@code EnumBeeChromosome.HUMIDITY}'s ordinal: deprecated, not on the panel, copied from the first parent (A10). */
    public static final int PE_CHROMOSOME_HUMIDITY = 6;

    /**
     * The panel's row order against {@code EnumBeeChromosome}'s ordinal order (A12), row 0 first.
     *
     * <p>The two orders are <b>not</b> the same - the enum runs SPECIES, SPEED, LIFESPAN, FERTILITY,
     * TEMPERATURE_TOLERANCE, NOCTURNAL, HUMIDITY, HUMIDITY_TOLERANCE, TOLERANT_FLYER, CAVE_DWELLING, FLOWER_PROVIDER,
     * FLOWERING, TERRITORY, EFFECT ({@code EnumBeeChromosome.java}, Forestry 4.10.17) - so this table is what makes row 1
     * mean 寿命 and not 速度. As ints, because this file may not name a Forestry type.</p>
     */
    private static final int[] PE_ROW_CHROMOSOME = { 0, 2, 1, 11, 10, 3, 12, 13, 4, 7, 5, 8, 9 };

    // The five absolute slots the two nests share; the two columns behind them differ per variant and are asked for.
    private static final int PE_SLOT_OP1 = 0;
    private static final int PE_SLOT_OP2 = 1;
    private static final int PE_SLOT_A = 2;
    private static final int PE_SLOT_B = 3;
    private static final int PE_SLOT_C = 4;

    private static final String PE_NBT_TAB = "peOpTab";
    private static final String PE_NBT_SELECTION = "peSelection";
    private static final String PE_NBT_ALLELES = "peAllele";
    private static final String PE_NBT_BEE_TYPE = "peBeeType";
    private static final String PE_NBT_GATE = "peGate";
    private static final String PE_NBT_CROSS = "peCrossIndex";
    private static final String PE_NBT_STATUS = "peStatus";
    /** The sub-tag Forestry keeps a genome in ({@code Genome.java:161}) - the one key operation 2 is allowed to rewrite. */
    private static final String PE_NBT_GENOME = "Genome";

    /** The block this port belongs to; the role switch and the inventory region are read through it. */
    private final MTEHatchProjectEBase pe$host;
    private final int pe$slotCount;
    /** The dice of the growth draw, and <b>this port's own</b>: a per-second draw from a field, never {@code Math.random}. */
    private final Random pe$random = new Random();

    private int pe$opTab;
    /** Thirteen row states, row 0 = species row with seven of them (D8, D11); every row starts at "A as is". */
    private final int[] pe$selection = new int[PE_ROW_COUNT];
    /** Twelve allele picks, -1 = "leave the carrier's own allele for that chromosome". */
    private final int[] pe$alleleIndex = new int[PE_ALLELE_ROWS];
    /** 0 = drone, 1 = princess: what the confirmed cross-breed conjures into C (D9). */
    private int pe$beeTypeChoice;
    /** Red nest only: ticks left on the single global gate (D4). */
    private int pe$cooldownTicks;
    /** Pan nest only: which of the pair's several mutation results the player chose (D14), an index into that list. */
    private int pe$crossIndex;
    private int pe$statusCode = PE_BEE_STATUS_IDLE;

    protected MTEHatchBeePort(MTEHatchProjectEBase host, int slotCount, String variant, int aTier,
        String[] aDescription) {
        // The inventory is this region and nothing else, so the parent is handed the slot count and not getSlots(tier).
        super("pe.bee_" + variant + "." + slotCount, aTier, slotCount, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$slotCount = slotCount;
        // 排序会把蜂压到最前面的槽位，那会把这一段区域的绝对下标打乱（每个动作都按槽位下标走）。
        this.disableSort = true;
        for (int row = 0; row < pe$selection.length; row++) pe$selection[row] = 0;
        for (int row = 0; row < pe$alleleIndex.length; row++) pe$alleleIndex[row] = -1;
    }

    /** The block this port belongs to: the role switch, the ME output and the tile view all come from it. */
    protected final MTEHatchProjectEBase pe$host() {
        return pe$host;
    }

    // ---------------------------------------------------------------- the region

    /** Size of this port's inventory region. */
    public final int pe$slotCount() {
        return pe$slotCount;
    }

    /**
     * One past the last slot: the parent points this at {@code getSlots(mTier)} ({@code MTEHatchInputBus.java:254-256}),
     * which would turn a real slot of this region into the ghost-circuit slot.
     */
    @Override
    public int getCircuitSlot() {
        return pe$slotCount;
    }

    @Override
    public boolean isValidSlot(int aIndex) {
        return aIndex >= 0 && aIndex < pe$slotCount;
    }

    // ---------------------------------------------------------------- what the two variants answer differently

    /** Whether this is the pan-galactic nest: {@link PeBeeSwarm}'s {@code celestial} flag, and the same word in every call. */
    protected abstract boolean pe$celestial();

    /** The first slot of operation 4's column (4A). */
    protected abstract int pe$dupeSlotA();

    /** The second slot of operation 4's column (4B). */
    protected abstract int pe$dupeSlotB();

    /** The first slot of operation 6's column (6A, the drone's slot). */
    protected abstract int pe$sixSlotA();

    /** The second slot of operation 6's column (6B, the princess's slot). */
    protected abstract int pe$sixSlotB();

    /** The cross-breed's mutation block slot (D7), or {@code -1} on the nest that has none. */
    protected int pe$dSlot() {
        return -1;
    }

    /** Whether {@code action} is behind the red nest's single global gate; the pan nest answers {@code false} for all (D4). */
    protected abstract boolean pe$gated(byte action);

    /**
     * What one deposited bee adds to a row, {@code [male, female]} (A2).
     *
     * <p>Red: a drone one male, a princess one female, a queen both. Pan: its row carries the single rate in both columns
     * ({@link PeBeeSwarm}), so every type adds one to each column and the rate grows by one however it is read.</p>
     *
     * @return {@code null} for a type this nest cannot deposit (a larva, or nothing at all)
     */
    protected abstract long[] pe$depositAmounts(int beeType);

    // ---------------------------------------------------------------- the frozen panel API

    public final int pe$opTab() {
        return pe$opTab;
    }

    /** Sets the operation tab; an index outside {@code 0..5} is refused with {@link #PE_BEE_STATUS_BAD_REQUEST}. */
    public final void pe$setOpTab(int tab) {
        if (tab < 0 || tab >= PE_TAB_COUNT) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        pe$opTab = tab;
    }

    /** One row's selection (D8, D11), rows {@code 0..12} with row 0 the species row; out of range reads 0. */
    public final int pe$selection(int row) {
        return row < 0 || row >= PE_ROW_COUNT ? 0 : pe$selection[row];
    }

    /** One allele picker's index into {@code PeBeeLink.pe$allelesOf(chromosome)}, rows {@code 0..11}, -1 for "no pick". */
    public final int pe$alleleIndex(int row) {
        return row < 0 || row >= PE_ALLELE_ROWS ? -1 : pe$alleleIndex[row];
    }

    /**
     * The display name of the allele the picker of row {@code row} selects <b>on this port</b>, or {@code null} when there
     * is no name to show.
     *
     * <p><b>Why a name at all.</b> The number a picker shows is an index into {@link PeBeeLink#pe$allelesOf(int)}, i.e. that
     * chromosome's alleles sorted by UID - "寿命 #13" tells a player nothing, and that is exactly what was reported. Row to
     * chromosome is answered by {@link #PE_ROW_CHROMOSOME}, the same table the apply path writes with and never a second copy
     * in the page: a copy would be free to drift, and then the name on screen would not be the allele that gets written.</p>
     *
     * <p><b>Reads this port's own pick</b>, {@link #pe$alleleIndex(int)} - the array a press writes and a save restores. That
     * is the server's answer; a client's copy of this port never receives it (see {@link #pe$alleleNameAt(int, int)}, which
     * is what the panel uses). It goes through the very same resolution, D16a numbering included, so the name this port
     * writes down and the name the panel prints for that pick can only differ by the pick itself.</p>
     */
    public final String pe$alleleChoiceName(int row) {
        return pe$alleleNameAt(row, pe$alleleIndex(row));
    }

    /**
     * The same row to chromosome to name mapping for a pick <b>this port did not choose itself</b> - in practice the index
     * the panel is drawing, which arrives in the snapshot rather than through this port.
     *
     * <p>The page cannot use {@link #pe$alleleChoiceName(int)} alone: the number it prints comes from
     * {@code PEGTHatchPatternContainer#pe$beeAllele(int)}, and a snapshot only ever reaches the window
     * ({@code PEGTHatchNetwork.BeeHandler} hands it to {@code pe$applyBeeSnapshot}), never this port - only a save restores
     * the pick array here. So on a client {@link #pe$alleleIndex(int)} is {@code -1} for every row, and a page that trusted
     * it would print {@code #n} forever, i.e. exactly the readout this change is meant to replace.</p>
     *
     * <p><b>Every {@code null} is a case with nothing to name:</b> a row outside the twelve pickers (the species row has
     * none), a negative pick ({@code -1} is "never stepped"), a pick past the end of a list that shrank since the save was
     * written, a UID the registry no longer knows (a pack change), an allele whose name is blank, and Forestry being absent,
     * which answers an empty allele list. The page prints its own {@code #n} for all of them, so a client without Forestry
     * keeps the number instead of an empty line.</p>
     *
     * <p><b>A name is only half an answer once two mods register the same one</b> (D16a): this pack's lifespan chromosome
     * carries thirteen entries because two mods each add their own "瞬灭" and "永生" under different UIDs with
     * the same localized name, and two rows reading "永生" cannot be told apart at all. The number appended by
     * {@link #pe$numberedName(List, int)} is what makes "which one am I picking" answerable.</p>
     */
    public final String pe$alleleNameAt(int row, int pick) {
        if (row < 0 || row >= PE_ALLELE_ROWS || pick < 0) return null;
        final List<String> alleles = PeBeeLink.pe$allelesOf(PE_ROW_CHROMOSOME[row + 1]);
        if (alleles == null || pick >= alleles.size()) return null;
        return pe$numberedName(alleles, pick);
    }

    /**
     * The same row to chromosome to <b>effect string</b> mapping for a pick this port did not choose itself - the twin of
     * {@link #pe$alleleNameAt(int, int)}, and {@code null} for exactly the same cases.
     *
     * <p><b>Why it is a second accessor and not a field of the first.</b> A name and a number are independently
     * available: an allele can carry a name with no readable value (a flower provider, an effect) and a value whose
     * chromosome the page still wants written without a name. The page prints the name and, only when this answers
     * something, the value after it - so "no number" must stay distinguishable from "no allele", which is why this never
     * invents a placeholder.</p>
     *
     * <p>The number itself is {@link PeBeeLink#pe$alleleEffect(int, String)}'s: the wiki's own conversion, in the one
     * class allowed to touch Forestry. Row to chromosome is {@link #PE_ROW_CHROMOSOME} here as well, never a second copy
     * in the page - a copy could drift and the panel would then describe a different chromosome than the apply path
     * writes.</p>
     */
    public final String pe$alleleEffectAt(int row, int pick) {
        if (row < 0 || row >= PE_ALLELE_ROWS || pick < 0) return null;
        final List<String> alleles = PeBeeLink.pe$allelesOf(PE_ROW_CHROMOSOME[row + 1]);
        if (alleles == null || pick >= alleles.size()) return null;
        return PeBeeLink.pe$alleleEffect(PE_ROW_CHROMOSOME[row + 1], alleles.get(pick));
    }

    /**
     * The name of {@code alleles.get(pick)}, tailed with {@code " #n"} when that chromosome registers the same display
     * name more than once (D16a).
     *
     * <p><b>Why a number at all.</b> A picker's index is only meaningful while the names it points at are distinct, and two
     * mods registering one trait each is enough to break that: this pack's lifespan chromosome carries two "瞬灭" and
     * two "永生" under different UIDs, so the picks that point at them printed identical labels and a player had no
     * way to say which of the two he was choosing. The number is that name's position among the entries carrying it,
     * one-based, so every label stays derivable from the list alone - no state, no per-UID table, and nothing for a save to
     * keep in sync with a registry that a pack update may have reordered.</p>
     *
     * <p><b>Every member of a colliding group is numbered, never just the later ones.</b> A lone "永生" printed beside
     * "永生 #2" reads as two different traits - the very confusion this numbering removes. Numbering the whole group
     * makes the pair read as one trait that two mods registered, which is what it is.</p>
     *
     * <p><b>The tail is a glyph sequence, not prose.</b> {@code " #2"} is punctuation and a digit, identical in every
     * language, so no language file gains a key and no pack has to translate it; names that collide only in their blank
     * form stay {@code null} (the caller's {@code #n} fallback) rather than becoming an empty numbered group.</p>
     */
    private static String pe$numberedName(List<String> alleles, int pick) {
        final String name = PeBeeLink.pe$alleleName(alleles.get(pick));
        if (name == null || name.trim().isEmpty()) return null;
        int occurrence = 0;
        int carrying = 0;
        for (int index = 0; index < alleles.size(); index++) {
            if (!name.equals(PeBeeLink.pe$alleleName(alleles.get(index)))) continue;
            carrying++;
            if (index <= pick) occurrence++;
        }
        return carrying > 1 ? name + " #" + occurrence : name;
    }

    public final int pe$beeTypeChoice() {
        return pe$beeTypeChoice;
    }

    /**
     * The mutation results the picker walks, in the order the press picks them (D14): the pair's candidates sorted by
     * species UID on the pan nest, an empty array on the red nest, which never shows a picker because it draws its
     * result from the candidates itself.
     *
     * <p><b>Only the tab that shows it pays for it.</b> The panel draws this list on the second tab alone, yet
     * {@link PEGTHatchNetwork.BeeSnapshot} rebuilds a whole snapshot once per tick while a window is open: answering it
     * on every tick of every tab spent a Forestry mutation-table query plus a genome read per parent on an answer nobody
     * was looking at. Off that tab the answer is the empty array - the same "nothing to choose" the panel already
     * understands - and the snapshot taken after the player switches carries the real list.</p>
     *
     * <p><b>Reading this is what clamps the stored choice.</b> An index means nothing without the list it indexes, so a
     * list that shrank - slot D changed under it, a mod was removed - rewrites {@link #pe$crossIndex} into the list that
     * exists now; the panel and {@link PEGTHatchNetwork.BeeSnapshot} therefore read the list first and the index second
     * and always receive a pair. An empty result stays empty rather than becoming a one-entry list, so a caller can
     * tell "nothing to choose" from "the first candidate". The clamp is skipped along with the scan on the other tabs,
     * which leaves the stored index untouched instead of having a look at another tab reset it; a press clamps its own
     * copy of the candidates ({@code pe$onCross}), so no correctness rides on this read happening off-tab.</p>
     */
    public final String[] pe$crossResults() {
        // 候选表只画在第 2 页签（GUI 那个按钮的可见性就是 tab == 2），别的页签读它等于每 tick 白跑一趟突变表。
        if (pe$opTab() != 2) return new String[0];
        final List<String> results = pe$crossCandidates();
        pe$crossIndex = pe$clampCross(pe$crossIndex, results.size());
        return results.toArray(new String[0]);
    }

    /** Which candidate {@link #pe$crossResults()} chose, always inside that list once it has been read for this state. */
    public final int pe$crossIndex() {
        return pe$crossIndex;
    }

    /** Ticks left on the red nest's gate; always 0 on the pan nest, which has none (D4). */
    public final int pe$cooldownTicks() {
        return pe$cooldownTicks;
    }

    public final int pe$statusCode() {
        return pe$statusCode;
    }

    /** The three population rows' species UIDs, {@code null} where the block holds nothing for that row. */
    public final String[] pe$speciesUids() {
        final String[] rows = pe$storedRows();
        final String[] uids = new String[PE_SPECIES_ROWS];
        for (int index = 0; index < uids.length; index++) {
            final String[] fields = pe$fields(rows[index]);
            uids[index] = fields == null ? null : fields[0];
        }
        return uids;
    }

    /** The three rows' rates as {@code [male, female]} pairs, i.e. six entries, {@code 0} where a row holds nothing. */
    public final long[] pe$speciesRates() {
        final String[] rows = pe$storedRows();
        final long[] rates = new long[PE_SPECIES_ROWS * 2];
        for (int index = 0; index < PE_SPECIES_ROWS; index++) {
            final String[] fields = pe$fields(rows[index]);
            if (fields == null) continue;
            rates[index * 2] = pe$parse(fields[1], 0L);
            rates[index * 2 + 1] = pe$parse(fields[2], 0L);
        }
        return rates;
    }

    /** The three rows' freeze switches (A6). */
    public final boolean[] pe$speciesFrozen() {
        final String[] rows = pe$storedRows();
        final boolean[] frozen = new boolean[PE_SPECIES_ROWS];
        for (int index = 0; index < PE_SPECIES_ROWS; index++) {
            final String[] fields = pe$fields(rows[index]);
            frozen[index] = fields != null && Boolean.parseBoolean(fields[3]);
        }
        return frozen;
    }

    // ---------------------------------------------------------------- the one entry the panel presses

    /**
     * <b>Every button of the panel arrives here, server side.</b> The order of the gates is the order in which a refusal
     * has to be reported: no Forestry (A11), then the row switch, then the red nest's gate (D4) - and only then the
     * action's own preconditions, so a press that cannot be honoured never charges EMC or eats a bee.
     */
    public final void pe$apply(byte action, int value) {
        if (!PeBeeLink.pe$present()) {
            pe$statusCode = PE_BEE_STATUS_NO_FORESTRY;
            return;
        }
        if (!functional()) {
            pe$statusCode = PE_BEE_STATUS_ROLE_OFF;
            return;
        }
        if (pe$gated(action) && pe$cooldownTicks > 0) {
            pe$statusCode = PE_BEE_STATUS_GATE;
            return;
        }
        switch (action) {
            case PE_BEE_ACT_TAB:
                pe$onTab(value);
                break;
            case PE_BEE_ACT_CYCLE:
                pe$onCycle(value);
                break;
            case PE_BEE_ACT_ALLELE:
                pe$onAllele(value);
                break;
            case PE_BEE_ACT_BEETYPE:
                pe$onBeeType(value);
                break;
            case PE_BEE_ACT_PURIFY:
                pe$onPurify(action);
                break;
            case PE_BEE_ACT_MODIFY_APPLY:
                pe$onModify(action);
                break;
            case PE_BEE_ACT_EQUIVALIZE:
                pe$onEquivalize(action);
                break;
            case PE_BEE_ACT_DUPLICATE:
                pe$onDuplicate(action);
                break;
            case PE_BEE_ACT_SEND:
                pe$onSend(action);
                break;
            case PE_BEE_ACT_FREEZE:
                pe$onFreeze(action, value);
                break;
            case PE_BEE_ACT_EXTINCT:
                pe$onExtinct(action, value);
                break;
            case PE_BEE_ACT_MERCY:
                pe$onMercy(action, value);
                break;
            case PE_BEE_ACT_KILL_SIX:
                pe$onKillSix(action);
                break;
            case PE_BEE_ACT_CROSS:
                pe$onCross(value);
                break;
            default:
                pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
                break;
        }
        markDirty();
    }

    private void pe$onTab(int value) {
        if (value < 0 || value >= PE_TAB_COUNT) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        pe$opTab = value;
        pe$statusCode = PE_BEE_STATUS_OK;
    }

    private void pe$onCycle(int value) {
        final int row = value >>> 3;
        final int direction = value & 1;
        if (row < 0 || row >= PE_ROW_COUNT) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        // 模数是这一行自己的：性状行只转 0..5，永远走不到物种行多出来的第 7 态（D11）。
        final int count = pe$stateCount(row);
        final int state = pe$selection[row];
        pe$selection[row] = direction == 0 ? (state + 1) % count : (state + count - 1) % count;
        pe$statusCode = PE_BEE_STATUS_OK;
    }

    /**
     * Steps one picker through the alleles registered for its chromosome.
     *
     * <p>The low half of {@code value} is read as a signed short, so both {@code (row << 16) | -1} written by hand and
     * {@code (row << 16) | 0xFFFF} written by the wire spell "previous". A step off either end wraps, and a picker that
     * has never been touched starts at the first allele going forward and the last going back.</p>
     */
    private void pe$onAllele(int value) {
        final int row = value >>> 16;
        final int delta = (short) (value & 0xFFFF);
        if (row < 0 || row >= PE_ALLELE_ROWS || (delta != 1 && delta != -1)) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        final List<String> alleles = PeBeeLink.pe$allelesOf(PE_ROW_CHROMOSOME[row + 1]);
        if (alleles == null || alleles.isEmpty()) {
            pe$statusCode = PE_BEE_STATUS_NO_ALLELES;
            return;
        }
        final int current = pe$alleleIndex[row];
        final int next;
        if (current < 0 || current >= alleles.size()) {
            next = delta > 0 ? 0 : alleles.size() - 1;
        } else {
            next = (current + delta + alleles.size()) % alleles.size();
        }
        pe$alleleIndex[row] = next;
        pe$statusCode = PE_BEE_STATUS_OK;
    }

    private void pe$onBeeType(int value) {
        if (value != PeBeeLink.PE_TYPE_DRONE && value != PeBeeLink.PE_TYPE_PRINCESS) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        pe$beeTypeChoice = value;
        pe$statusCode = PE_BEE_STATUS_OK;
    }

    /**
     * D14's result picker: one step through the pan nest's candidates, forwards ({@code +1}) or back ({@code -1}), biting
     * its own tail at either end.
     *
     * <p><b>What it refuses, and why those codes.</b> The red nest has no picker at all - it draws one of its admissible
     * candidates at random - so a press there is the wrong variant, exactly like a mercy on the red row. On the pan nest a
     * pair with no candidate at all answers {@code NO_MUTATION}: the same two bees fail the cross-breed for the same
     * reason, and saying "no mutation" is more use than calling a well-formed request malformed. Fewer than two
     * candidates cannot happen from the panel - the button is not drawn - so that press, and a delta that is not the one
     * documented pair of values, is a request this panel never sends.</p>
     */
    private void pe$onCross(int value) {
        if (!pe$celestial()) {
            pe$statusCode = PE_BEE_STATUS_WRONG_VARIANT;
            return;
        }
        if (value != 1 && value != -1) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        final List<String> candidates = pe$crossCandidates();
        if (candidates.isEmpty()) {
            pe$statusCode = PE_BEE_STATUS_NO_MUTATION;
            return;
        }
        if (candidates.size() < 2) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        // 先钳再走一步：存档里那一份可能来自候选更多的时候（换了 D 槽、卸了个模组），按现在的长度钳过再取模才是"绕一圈"。
        final int current = pe$clampCross(pe$crossIndex, candidates.size());
        pe$crossIndex = (current + value + candidates.size()) % candidates.size();
        pe$statusCode = PE_BEE_STATUS_OK;
    }

    /**
     * Operation 1: the bee in slot 0 keeps what it expresses and loses its hidden alleles (A3).
     *
     * <p>The seam answers {@code void}: a genome it cannot rebuild is left exactly as it was, on purpose, because a
     * half-rewritten genome is worse than an impure one. So the press is judged by the bee itself afterwards - a bee that
     * is still not pure is a refusal with its own status, never an OK over an unchanged slot (P6). An already pure bee
     * passes, which is what makes pressing twice harmless.</p>
     */
    private void pe$onPurify(byte action) {
        final ItemStack bee = pe$bee(PE_SLOT_OP1);
        if (bee == null) {
            pe$statusCode = pe$stack(PE_SLOT_OP1) == null ? PE_BEE_STATUS_EMPTY_SLOT : PE_BEE_STATUS_NOT_A_BEE;
            return;
        }
        PeBeeLink.pe$purifySpecies(bee);
        if (!PeBeeLink.pe$isPureSpecies(bee)) {
            pe$statusCode = PE_BEE_STATUS_NOT_PURE;
            return;
        }
        pe$succeeded(action);
    }

    /**
     * Operation 2: the twelve picks are written into the bee in slot 1, which keeps its species and its type.
     *
     * <p>The rebuilt genome comes from {@link PeBeeLink#pe$buildBee} with the carrier's own species UID, so every
     * chromosome the pickers do not name falls back to that species' template - which is the point of "gene modification":
     * the result is a template plus twelve chosen traits, not a puzzle of hidden alleles. The deprecated HUMIDITY
     * chromosome is not on the panel and is copied from the carrier itself (A10); the species chromosome cannot be chosen
     * here at all, because {@code pe$buildBee} fixes it to the requested species.</p>
     */
    private void pe$onModify(byte action) {
        final ItemStack carrier = pe$bee(PE_SLOT_OP2);
        if (carrier == null) {
            pe$statusCode = pe$stack(PE_SLOT_OP2) == null ? PE_BEE_STATUS_EMPTY_SLOT : PE_BEE_STATUS_NOT_A_BEE;
            return;
        }
        final String species = PeBeeLink.pe$speciesUid(carrier);
        final int type = PeBeeLink.pe$beeType(carrier);
        if (species == null || type < PeBeeLink.PE_TYPE_DRONE || type > PeBeeLink.PE_TYPE_QUEEN) {
            pe$statusCode = PE_BEE_STATUS_NOT_A_BEE;
            return;
        }
        final Map<Integer, List<String>> chromosomes = new HashMap<>();
        for (int row = 0; row < PE_ALLELE_ROWS; row++) {
            final int pick = pe$alleleIndex[row];
            if (pick < 0) continue;
            final int chromosome = PE_ROW_CHROMOSOME[row + 1];
            final List<String> alleles = PeBeeLink.pe$allelesOf(chromosome);
            if (alleles == null || pick >= alleles.size()) {
                pe$statusCode = PE_BEE_STATUS_NO_ALLELES;
                return;
            }
            chromosomes.put(chromosome, pe$purePair(alleles.get(pick)));
        }
        if (chromosomes.isEmpty()) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        final List<String> humidity = pe$humidityPair(carrier);
        if (humidity != null) chromosomes.put(PE_CHROMOSOME_HUMIDITY, humidity);

        final ItemStack rebuilt = PeBeeLink.pe$buildBee(species, type, chromosomes);
        if (rebuilt == null || rebuilt.getTagCompound() == null) {
            pe$statusCode = PE_BEE_STATUS_BUILD_FAILED;
            return;
        }
        // 就地改写这一槽的蜂（A3）：物品与数量不动，只换 "Genome" 这一个子标签。
        // 手法与 PeBeeLink#pe$purifySpecies 相同：拷一份载体自己的整份 B 标签，只把 Genome 换掉，再整份写回。
        // getMemberStack 造出来的是一份"新蜂"，它的整份标签只带默认值，直接顶上去会连这些键一起丢掉：
        // "Mate"（IndividualLiving.java:51-55 只在交配过时写出，已交配公主蜂的父本就是她全部后代的另一半）、
        // "GEN"（Bee.java:143-145 只在代数 > 0 时写出）、"NA"（Bee.java:139-141 只在非自然蜂身上写出）、
        // "IsAnalyzed"（Individual.java:46-48 恒写成 false，于是分析过的蜂会变回未分析）、
        // "Health"/"MaxH"（IndividualLiving.java，剩余血量与上限，会被重置成满血），
        // 以及这一版林业之后新增的任何键——整份保留意味着它们全都不用在这里点名。
        final NBTTagCompound rebuiltTag = rebuilt.getTagCompound();
        final NBTTagCompound carrierTag = carrier.getTagCompound();
        if (rebuiltTag == null || carrierTag == null || !rebuiltTag.hasKey(PE_NBT_GENOME)) {
            pe$statusCode = PE_BEE_STATUS_BUILD_FAILED;
            return;
        }
        final NBTTagCompound kept = (NBTTagCompound) carrierTag.copy();
        kept.setTag(PE_NBT_GENOME, rebuiltTag.getCompoundTag(PE_NBT_GENOME));
        carrier.setTagCompound(kept);
        pe$succeeded(action);
    }

    /**
     * Operation 3 confirm: A and B are read, the species row decides what is conjured, and the bee lands in C (D9, D11).
     * A and B are destroyed, C is never read, and an occupied C refuses the whole press - a bee that is already there is
     * not this action's to void.
     *
     * <p><b>Row 0 is this action's species argument, and only its seventh state is a mutation.</b> States 0-5 name a
     * species one of the parents already carries - the one it expresses, or the one its species chromosome hides - so
     * those presses never consult the mutation table, and a pair Forestry has no mutation for still crosses. Demanding a
     * mutation for every press is what made "inherit A" hand back the mutation's species and made an unmutatable pair
     * refuse outright (M-3).</p>
     *
     * <p><b>State 6 is the mutation, and the only state that reads the table.</b> One parent pair may carry several
     * results (D14), so the candidates are read as a list first: empty means the table knows no result for these two
     * bees at all ({@code NO_MUTATION}). Then the nests part ways. The pan nest has no D slot ({@code pe$dSlot()} is
     * {@code -1}) and ignores resource conditions, so every candidate is feasible and the <b>player</b> chooses one
     * through {@link #PE_BEE_ACT_CROSS} (D12); the red nest judges slot D path by path (D13) and, when more than one
     * candidate survives, draws one of them from this port's own {@link #pe$random}. An empty feasible set is
     * {@code MUTATION_BLOCK}: the table knows results for these parents, this nest satisfies none of them.</p>
     *
     * <p>Every state ends the same way: the requested species, twice, in the species chromosome, because
     * {@code PeBeeLink.pe$buildBee} pins that slot to its own argument (D8's 必定为纯种).</p>
     */
    private void pe$onEquivalize(byte action) {
        final ItemStack first = pe$bee(PE_SLOT_A);
        final ItemStack second = pe$bee(PE_SLOT_B);
        if (first == null || second == null) {
            pe$statusCode = pe$stack(PE_SLOT_A) == null || pe$stack(PE_SLOT_B) == null ? PE_BEE_STATUS_EMPTY_SLOT
                : PE_BEE_STATUS_NOT_A_BEE;
            return;
        }
        if (pe$stack(PE_SLOT_C) != null) {
            pe$statusCode = PE_BEE_STATUS_OUTPUT_BUSY;
            return;
        }
        // 第 0 行的态就是这里的品种参数（D11）。0/1 与 2/4 读的是同一条等位基因，区别在语义：0/1 是"A / B 原样"，
        // 那只蜂自己可能是杂交，而 pe$buildBee 照样把品种槽钉成请求的那一个；2/4 是玩家直接点名显性纯合。
        final int speciesChromosome = PE_ROW_CHROMOSOME[0];
        final String result;
        switch (pe$selection[0]) {
            case 0:
                result = PeBeeLink.pe$speciesUid(first);
                break;
            case 1:
                result = PeBeeLink.pe$speciesUid(second);
                break;
            case 2:
                result = PeBeeLink.pe$activeAllele(first, speciesChromosome);
                break;
            case 3:
                result = PeBeeLink.pe$inactiveAllele(first, speciesChromosome);
                break;
            case 4:
                result = PeBeeLink.pe$activeAllele(second, speciesChromosome);
                break;
            case 5:
                result = PeBeeLink.pe$inactiveAllele(second, speciesChromosome);
                break;
            case 6:
                // 只有杂交这一态查突变表、也只有这一态看 D 槽。同一个父本对可能登记了多个结果（D14），所以先收全部候选：
                // 候选为空 = 表里根本没有这对父本（NO_MUTATION），再按 D 槽筛出可行的那些，筛空 = 有登记但一个都不满足
                // （MUTATION_BLOCK）。两个拒绝必须分开，否则玩家不知道该去换 D 槽还是该承认这对蜂根本不能杂交。
                final List<String> all = PeBeeLink.pe$mutationResults(first, second, null, true);
                if (all.isEmpty()) {
                    pe$statusCode = PE_BEE_STATUS_NO_MUTATION;
                    return;
                }
                // 天界仓没有 D 槽、也忽略全部资源条件（D12），所以它的可行候选就是全部候选；红物质仓按路径判 D 槽（D13）。
                final List<String> feasible = pe$celestial() ? all
                    : PeBeeLink.pe$mutationResults(first, second, pe$stack(pe$dSlot()), false);
                if (feasible.isEmpty()) {
                    pe$statusCode = PE_BEE_STATUS_MUTATION_BLOCK;
                    return;
                }
                if (pe$celestial()) {
                    // 天界：玩家自选，下标按 uid 排序定下来（跨客户端 / 跨存档同一个下标），存档里那一份越界就钳回来。
                    pe$crossIndex = pe$clampCross(pe$crossIndex, feasible.size());
                    result = feasible.get(pe$crossIndex);
                } else {
                    // 红物质：不选。唯一候选就是它，不掷骰子（骰子与每秒结算共用，没有选择时不该多走一步）；真冲突时
                    // 从可行候选里随机取一个，骰子就是每秒结算那一颗，不是这里新开的一颗。
                    result = feasible.size() == 1 ? feasible.get(0) : feasible.get(pe$random.nextInt(feasible.size()));
                }
                break;
            default:
                pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
                return;
        }
        if (result == null || result.isEmpty()) {
            pe$statusCode = PE_BEE_STATUS_UNRESOLVED_ALLELE;
            return;
        }
        final Map<Integer, List<String>> chromosomes = new HashMap<>();
        // 物种那一行不进这个循环：pe$buildBee 把品种槽钉成请求的那一个等位对，第 0 行的等位对进不了蜂；十二个性状行照旧。
        for (int row = 1; row < PE_ROW_COUNT; row++) {
            final List<String> pair = pe$resolvedPair(row, first, second);
            if (pair == null) {
                pe$statusCode = PE_BEE_STATUS_UNRESOLVED_ALLELE;
                return;
            }
            chromosomes.put(PE_ROW_CHROMOSOME[row], pair);
        }
        final List<String> humidity = pe$humidityPair(first);
        if (humidity != null) chromosomes.put(PE_CHROMOSOME_HUMIDITY, humidity);

        final int type = pe$beeTypeChoice == PeBeeLink.PE_TYPE_PRINCESS ? PeBeeLink.PE_TYPE_PRINCESS
            : PeBeeLink.PE_TYPE_DRONE;
        final ItemStack built = PeBeeLink.pe$buildBee(result, type, chromosomes);
        if (built == null) {
            pe$statusCode = PE_BEE_STATUS_BUILD_FAILED;
            return;
        }
        mInventory[PE_SLOT_A] = null;
        mInventory[PE_SLOT_B] = null;
        mInventory[PE_SLOT_C] = built;
        pe$succeeded(action);
    }

    /**
     * Operation 4 "swarms evolve": the same bee again in 4B, paid for in EMC (A9).
     *
     * <p><b>The stack is the unit of work, and every bee of it is priced.</b> The copy is as many bees as the source holds
     * and the wallet covers - one {@code min} - so a full stack costs its own number of prices instead of being handed
     * back for one. The affordable count is one integer division off a single balance read; a debit inside a per-bee loop
     * would be as many network calls as the stack has bees, and the first one that failed would leave the player charged
     * for a copy that never landed.</p>
     *
     * <p><b>Room is settled before money.</b> A 4B holding a different item answers {@code OUTPUT_BUSY} as it always did,
     * so nobody pays for bees with nowhere to land, while a 4B already holding this very bee takes what its maximum stack
     * size still leaves and the batch is cut to that - the bees an earlier press put there stay where they are. The tag
     * compound must survive, because the genome <i>is</i> the bee: the copy is made from the source stack, where a bare
     * {@code new ItemStack(item, count, damage)} would hand back bees with no genome. The source stack keeps its own
     * size; this action copies.</p>
     */
    private void pe$onDuplicate(byte action) {
        final ItemStack source = pe$bee(pe$dupeSlotA());
        if (source == null) {
            pe$statusCode = pe$stack(pe$dupeSlotA()) == null ? PE_BEE_STATUS_EMPTY_SLOT : PE_BEE_STATUS_NOT_A_BEE;
            return;
        }
        final int room = pe$dupeRoom(pe$dupeSlotB(), source);
        if (room <= 0) {
            pe$statusCode = PE_BEE_STATUS_OUTPUT_BUSY;
            return;
        }
        // PE_EMC_PRICE is 2^20 exactly, so doing the division in long keeps it exact for a balance past 2^53, where a
        // double quotient has already lost its low digits, and still matches the double price the debit is made with.
        final long affordable = (long) pe$balance() / (long) PE_EMC_PRICE;
        final long count = Math.min(Math.min(pe$bees(source), (long) room), affordable);
        if (count < 1L) {
            pe$statusCode = PE_BEE_STATUS_NO_EMC;
            return;
        }
        if (!pe$payEmc(PE_EMC_PRICE * (double) count)) {
            pe$statusCode = PE_BEE_STATUS_NO_EMC;
            return;
        }
        final ItemStack there = pe$stack(pe$dupeSlotB());
        if (there == null) {
            final ItemStack copy = source.copy();
            copy.stackSize = (int) count;
            mInventory[pe$dupeSlotB()] = copy;
        } else {
            there.stackSize += (int) count;
        }
        pe$succeeded(action);
    }

    /**
     * Operation 4 "send to the world": the two bees of that column become population (A2, A7).
     *
     * <p><b>Validate both, then deposit both, then clear both.</b> The third population row is a hard limit (D10), so with
     * three species already stored the second bee can be refused after the first was accepted - and a loop that clears each
     * slot as it goes has already taken the first bee out of the panel by then, which breaks the promise this class opens
     * with ("no slot is consumed"). Asking the population first for both columns at once, depositing both before either
     * slot is cleared, is what makes the press atomic in both directions: a refused second bee leaves the first one in its
     * slot too (P4).</p>
     *
     * <p><b>A slot is a stack, not a bee.</b> The press is worth every bee in the slot, so a stack of 64 drones deposits
     * {@code 64 x} the per-bee amount - reading the amount once per slot and then clearing the whole stack is what turned
     * a full stack into +1 male. The multiply saturates (see {@code pe$stacked}), and the clearing loop below still runs
     * only after every {@code pe$deposit} answered yes, so a full stack leaves the panel only when the population really
     * took every bee of it. One species per slot is all the per-bee read needs: 1.7.10 merges two stacks only when their
     * NBT matches, so a slot holding bees holds one species, and a slot whose genome is unreadable is refused as
     * before.</p>
     */
    private void pe$onSend(byte action) {
        final int[] slots = { pe$dupeSlotA(), pe$dupeSlotB() };
        final String[] species = new String[slots.length];
        final long[][] amounts = new long[slots.length][];
        int moves = 0;
        for (int index = 0; index < slots.length; index++) {
            final ItemStack bee = pe$bee(slots[index]);
            if (bee == null) {
                if (pe$stack(slots[index]) != null) {
                    pe$statusCode = PE_BEE_STATUS_NOT_A_BEE;
                    return;
                }
                continue;
            }
            final String uid = PeBeeLink.pe$speciesUid(bee);
            final long[] perBee = uid == null ? null : pe$depositAmounts(PeBeeLink.pe$beeType(bee));
            if (perBee == null) {
                pe$statusCode = PE_BEE_STATUS_NOT_A_BEE;
                return;
            }
            species[index] = uid;
            amounts[index] = pe$stacked(perBee, bee.stackSize);
            moves++;
        }
        if (moves == 0) {
            pe$statusCode = PE_BEE_STATUS_EMPTY_SLOT;
            return;
        }
        if (!pe$admits(species)) {
            pe$statusCode = PE_BEE_STATUS_POPULATION_FULL;
            return;
        }
        for (int index = 0; index < slots.length; index++) {
            if (species[index] == null) continue;
            if (!pe$deposit(species[index], amounts[index][0], amounts[index][1])) {
                pe$statusCode = PE_BEE_STATUS_POPULATION_FULL;
                return;
            }
        }
        for (int index = 0; index < slots.length; index++) {
            if (species[index] != null) mInventory[slots[index]] = null;
        }
        pe$succeeded(action);
    }

    /**
     * Whether the population would admit every species of {@code incoming}, asked before any of them is deposited.
     *
     * <p>The rule simulated is {@code PeBeeWorldData#pe$deposit}'s own: a species already listed accumulates, a species it
     * does not list takes a free row, and the third taken row is the limit (D10, A7). Nothing else writes the record between
     * this question and the deposits it guards - both run inside this one press on the server thread - so the answer is
     * exact, and {@code pe$deposit} stays the one authority that decides.</p>
     */
    private boolean pe$admits(String[] incoming) {
        final String[] rows = pe$storedRows();
        final List<String> held = new ArrayList<>(PE_SPECIES_ROWS);
        for (int index = 0; index < rows.length; index++) {
            final String[] fields = pe$fields(rows[index]);
            if (fields != null) held.add(fields[0]);
        }
        for (int index = 0; index < incoming.length; index++) {
            final String uid = incoming[index];
            if (uid == null || held.contains(uid)) continue;
            if (held.size() >= PE_SPECIES_ROWS) return false;
            held.add(uid);
        }
        return true;
    }

    private void pe$onFreeze(byte action, int value) {
        final String[] fields = pe$rowOf(value);
        if (fields == null) {
            pe$statusCode = value < 0 || value >= PE_SPECIES_ROWS ? PE_BEE_STATUS_BAD_REQUEST : PE_BEE_STATUS_EMPTY_ROW;
            return;
        }
        if (!pe$setFrozen(fields[0], !Boolean.parseBoolean(fields[3]))) {
            pe$statusCode = PE_BEE_STATUS_EMPTY_ROW;
            return;
        }
        pe$succeeded(action);
    }

    /** Red nest only: one species row goes and pays nothing (A4). */
    private void pe$onExtinct(byte action, int value) {
        if (pe$celestial()) {
            pe$statusCode = PE_BEE_STATUS_WRONG_VARIANT;
            return;
        }
        if (value < 0 || value >= PE_SPECIES_ROWS) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        final String[] fields = pe$rowOf(value);
        if (fields == null || !pe$removeSpecies(fields[0])) {
            pe$statusCode = PE_BEE_STATUS_EMPTY_ROW;
            return;
        }
        pe$succeeded(action);
    }

    /**
     * Pan nest only: one species row goes and pays {@code 2^20 x rate} combs of itself (A4, D3).
     *
     * <p>The payout comes first and the row is dropped only once <b>the whole of it</b> is in the network or in this block's
     * recovery ledger: a full ME output must cost the player a click, never a species. The rate is {@code max(male, female)},
     * the reading the pan nest uses everywhere ({@link PeBeeSwarm}).</p>
     */
    private void pe$onMercy(byte action, int value) {
        if (!pe$celestial()) {
            pe$statusCode = PE_BEE_STATUS_WRONG_VARIANT;
            return;
        }
        if (value < 0 || value >= PE_SPECIES_ROWS) {
            pe$statusCode = PE_BEE_STATUS_BAD_REQUEST;
            return;
        }
        final String[] fields = pe$rowOf(value);
        if (fields == null) {
            pe$statusCode = PE_BEE_STATUS_EMPTY_ROW;
            return;
        }
        final long rate = Math.max(pe$parse(fields[1], 0L), pe$parse(fields[2], 0L));
        if (!pe$payCombsWhole(fields[0], PeBeeSwarm.pe$extinctionPayout(true, rate))) return;
        if (!pe$removeSpecies(fields[0])) {
            pe$statusCode = PE_BEE_STATUS_EMPTY_ROW;
            return;
        }
        pe$succeeded(action);
    }

    /**
     * Operation 6: the kill.
     *
     * <p>Red: a pair is required - the drone in 6A and the princess in 6B - and each pair pays
     * {@link #PE_RED_KILL_COMBS} of each product entry of <b>the female slot's species</b> (D3). Pan: one bee is enough,
     * whichever of its two slots holds one, and it pays {@link PeBeeSwarm#PE_PARADISE_BASE} per product entry. Nothing is
     * taken unless the whole payout is committed or queued, and that rule is the same on both nests (P1).</p>
     *
     * <p><b>A stack is one press, and every bee of it is paid for.</b> The pan nest kills the whole stack at
     * {@code 2^20 x} its size; the red nest kills as many pairs as the two slots hold in common, at {@code 1024 x} that
     * many, and leaves the surplus of the larger stack in its slot - 64 drones against 8 princesses burns 8 pairs and
     * keeps 56 drones, where emptying both slots would destroy them unpaid. Both amounts are one saturating multiply and
     * reach the network as one amount through one bulk payout, so a press costs one expression and one write per slot
     * instead of a per-bee loop paying the network once per bee. A one-bee press is the {@code count == 1} case of the
     * same expressions and empties its slot exactly as it always did.</p>
     */
    private void pe$onKillSix(byte action) {
        if (pe$celestial()) {
            final int slot = pe$bee(pe$sixSlotA()) != null ? pe$sixSlotA() : pe$sixSlotB();
            final ItemStack bee = pe$bee(slot);
            if (bee == null) {
                pe$statusCode = pe$stack(pe$sixSlotA()) == null && pe$stack(pe$sixSlotB()) == null
                    ? PE_BEE_STATUS_EMPTY_SLOT
                    : PE_BEE_STATUS_NOT_A_BEE;
                return;
            }
            final String species = PeBeeLink.pe$speciesUid(bee);
            if (species == null) {
                pe$statusCode = PE_BEE_STATUS_NOT_A_BEE;
                return;
            }
            if (!pe$payCombsWhole(species, pe$mulSat(PeBeeSwarm.PE_PARADISE_BASE, pe$bees(bee)))) return;
            mInventory[slot] = null;
            pe$succeeded(action);
            return;
        }
        final ItemStack drone = pe$bee(pe$sixSlotA());
        final ItemStack princess = pe$bee(pe$sixSlotB());
        if (drone == null || princess == null) {
            pe$statusCode = pe$stack(pe$sixSlotA()) == null || pe$stack(pe$sixSlotB()) == null ? PE_BEE_STATUS_NEEDS_PAIR
                : PE_BEE_STATUS_NOT_A_BEE;
            return;
        }
        final String species = PeBeeLink.pe$speciesUid(princess);
        if (species == null) {
            pe$statusCode = PE_BEE_STATUS_NOT_A_BEE;
            return;
        }
        final long pairs = Math.min(pe$bees(drone), pe$bees(princess));
        if (!pe$payCombsWhole(species, pe$mulSat(PE_RED_KILL_COMBS, pairs))) return;
        pe$consume(pe$sixSlotA(), pairs);
        pe$consume(pe$sixSlotB(), pairs);
        pe$succeeded(action);
    }

    /** A press that went through: OK, and the red nest's gate starts counting from here (D4). */
    private void pe$succeeded(byte action) {
        pe$statusCode = PE_BEE_STATUS_OK;
        if (pe$gated(action)) pe$cooldownTicks = PE_GATE_TICKS;
    }

    // ---------------------------------------------------------------- the per-second population step

    /**
     * <b>One host-driven tick of a bee nest.</b> The gate counter runs on every tick; the population step runs once per
     * {@link #PE_TICKS_PER_SECOND} ticks, and only while the row is switched on - a switched-off row keeps its bees and
     * its population exactly as they are, which is what makes the panel switch safe to press.
     *
     * <p>The step itself is one second of a nest per stored row: the comb payout of that second at the rates the row
     * carried, then the growth draw, then the advanced rates written back through {@code PeBeeWorldData#pe$setRates}. The
     * payout therefore reads the numbers the second really had, and the stored numbers are the ones the next second starts
     * from - one draw, one write, no drift.</p>
     *
     * <p><b>A second that was not paid whole is not a second the row gets to grow in (P9).</b> The payout answers whether
     * every row of every product entry left the hatch; when it did not - the ME output refused a stack, the cap cut the
     * second short, or the species has no product any more - that row's rates are written back unchanged, so the nest stalls
     * at the population it had instead of growing on top of production it silently voided. Nothing is lost by the stall: the
     * stored rates are exactly the numbers the next second pays from, so once the output takes stacks again the very next
     * second pays the full amount and resumes growing from there - the seconds spent stalled paid nothing and grew nothing,
     * which is the honest pair. The two per-second diagnostics are this step's own and are cleared by the next whole second;
     * a press's answer is left alone.</p>
     */
    public final void pe$tick(long aTick) {
        if (!functional()) return;
        if (pe$cooldownTicks > 0) pe$cooldownTicks--;
        if (aTick % PE_TICKS_PER_SECOND != 0L) return;

        final Nest nest = pe$nest();
        if (nest == null) return;
        final int dim = nest.world.provider.dimensionId;
        final int x = nest.base.getXCoord();
        final int y = nest.base.getYCoord();
        final int z = nest.base.getZCoord();
        final String[] rows = nest.data.pe$rows(dim, x, y, z);
        for (int index = 0; index < rows.length; index++) {
            final String[] fields = pe$fields(rows[index]);
            if (fields == null) continue;
            final String species = fields[0];
            final long male = pe$parse(fields[1], 0L);
            final long female = pe$parse(fields[2], 0L);
            final boolean frozen = Boolean.parseBoolean(fields[3]);
            final int paid = pe$payCombsSecond(species, PeBeeSwarm.pe$combAmount(pe$celestial(), male, female, frozen));
            if (paid != PE_BEE_STATUS_OK) {
                pe$statusCode = paid;
                continue;
            }
            final long[] next = PeBeeSwarm
                .pe$rateAfterSecond(pe$celestial(), male, female, frozen, pe$random::nextDouble);
            nest.data.pe$setRates(dim, x, y, z, species, next[0], next[1]);
            if (pe$statusCode == PE_BEE_STATUS_OUTPUT_REFUSED || pe$statusCode == PE_BEE_STATUS_PAYOUT_TRUNCATED) {
                pe$statusCode = PE_BEE_STATUS_IDLE;
            }
        }
    }

    // ---------------------------------------------------------------- the comb payout

    /**
     * Every product entry of a species (D2: normal and specialities both, one for one), or {@code null} when the registry
     * names none for it.
     *
     * <p>An empty answer is a refusal of its own and never a zero payout (P3). A species allele a pack change removed from
     * the registry leaves the bee's genome holding a UID {@code PeBeeLink#pe$productsOf} cannot resolve, so a kill or a mercy
     * of that bee would otherwise destroy the bee or the population row and hand back nothing at all.</p>
     */
    private List<ItemStack> pe$products(String speciesUid) {
        if (speciesUid == null) return null;
        final List<ItemStack> products = PeBeeLink.pe$productsOf(speciesUid);
        return products == null || products.isEmpty() ? null : products;
    }

    /**
     * <b>The one-shot payout: all of it, or the bee stays.</b> {@code amount} of every product entry, committed through the
     * block's bulk path, with whatever the network cannot take right now queued in the block's recovery ledger.
     *
     * <p><b>Why this is not the per-second loop.</b> A mercy owes {@code 2^20 x rate} combs and a pan kill owes
     * {@code 2^20} (D3, A4), so the stack-row loop that suits one second of a small nest would be 16384 rows for a single
     * kill and unbounded for a large mercy - and the row cap that loop carried to keep the tick from hanging silently
     * turned those payouts into 6.25% of what they owed: 65536 combs left the hatch, the bee or the row was consumed
     * anyway, and the panel said OK (P1). The bulk path the block already owns is the answer: one lookup per
     * product entry, an exact {@code BigInteger} amount, no row count to trip over.</p>
     *
     * <p><b>Why "committed or queued" is airtight against being paid twice (P2).</b> The press consumes its input only after
     * this method answered {@code true}, and {@code true} means every product entry's whole amount is either in the ME
     * output or in {@code pe$recovery}, which is delivered on the block's own twenty-tick clock and saved with the block. So
     * there is no state in which the bee is gone and part of its payout is not owed to the player: a partial answer is
     * impossible by construction, which is what closes the farm where a full output paid the first product entry, refused
     * the second, kept the bee, and paid again on the next press.</p>
     *
     * <p><b>What it deliberately does not do.</b> It applies no rows 27/28 pass at all - neither
     * {@code pe$spectralAmount} nor {@link MTEHatchProjectEBase#pe$storeAmplified(ItemStack, long)}, which is the
     * amplified counterpart the per-second path {@link #pe$payCombsSecond} uses. Applying it here would multiply the amount
     * D3 specifies by an unbounded formula the plan never priced (both spectral rows ship off, so the default block pays
     * exactly the specified number). Stated here rather than left to be discovered.</p>
     *
     * @return whether the whole payout of every product entry is committed or queued; on {@code false} the status code says
     *         which refusal it was and nothing was consumed
     */
    private boolean pe$payCombsWhole(String speciesUid, long amount) {
        final List<ItemStack> products = pe$products(speciesUid);
        if (products == null) {
            pe$statusCode = PE_BEE_STATUS_NO_PRODUCT;
            return false;
        }
        if (amount <= 0L) return true;
        for (int index = 0; index < products.size(); index++) {
            final ItemStack product = products.get(index);
            if (product == null || product.getItem() == null) continue;
            if (pe$commitWhole(product, amount)) continue;
            pe$statusCode = PE_BEE_STATUS_OUTPUT_REFUSED;
            return false;
        }
        return true;
    }

    /**
     * One product entry's whole amount in one bulk insert; when the network cannot take it, the block's recovery ledger
     * takes it instead.
     *
     * <p><b>Why the amount travels as a {@code BigInteger}.</b> Because that is the shape
     * {@code MTEHatchProjectEBase#pe$storeBulk(ItemStack, BigInteger)} was written for: the one exact deposit, with what a
     * {@code long} cannot show kept beside the entry instead of wrapped or split. The ledger's own entry point is a
     * {@code long}, which is wide enough for every amount this class can owe - {@code PeBeeSwarm#pe$extinctionPayout}
     * saturates at {@link Long#MAX_VALUE} - so the two halves agree on the whole range of a nest.</p>
     */
    private boolean pe$commitWhole(ItemStack product, long amount) {
        if (pe$host == null || product == null || amount <= 0L) return false;
        if (pe$host.pe$storeBulk(product, BigInteger.valueOf(amount))) return true;
        pe$host.pe$recoverBigItem(product, amount);
        return true;
    }

    /**
     * <b>One second's payout, exact, in one call per product entry.</b> {@code amount} of every product entry is committed
     * once through {@link MTEHatchProjectEBase#pe$storeAmplified(ItemStack, long)}, which is rows 27 and 28 applied to the
     * whole amount instead of to one stack and which never narrows the result to an {@code int}.
     *
     * <p><b>Why the row loop had to go: two limits sat on the same boundary.</b> A row was at most
     * {@code getMaxStackSize()} - 1e9 under InfiniStack - and every row asked {@code pe$spectralAmount}, which amplifies
     * exactly and then narrows to an {@code int}: with the spectral row on and an exponent above 1, a 1e9 row paid
     * {@code Integer.MAX_VALUE} ({@code 2.147e9}) where {@code 177827941004} (E=1.25) or {@code 31622776601684} (E=1.5) was
     * owed. On top of that the rows were themselves capped per product entry, so a large second was cut short and
     * reported as such. Neither survives: the amount travels as a {@code long} into one exact {@code BigInteger} deposit,
     * so the only width in play is the ledger's own.</p>
     *
     * <p><b>What it still answers.</b> The same codes as before: {@link #PE_BEE_STATUS_NO_PRODUCT} when the registry names
     * nothing for that species, {@link #PE_BEE_STATUS_OK} when there is nothing to pay, and
     * {@link #PE_BEE_STATUS_OUTPUT_REFUSED} when the block refused a product - which stops the second there without
     * advancing the row, because the caller treats any non-OK answer as "that second did not happen" (P9).</p>
     *
     * @return {@link #PE_BEE_STATUS_OK} when every product entry's whole amount is committed or owed,
     *         {@link #PE_BEE_STATUS_OUTPUT_REFUSED} when the block refused one, and
     *         {@link #PE_BEE_STATUS_NO_PRODUCT} when the registry no longer names a product for that species
     */
    private int pe$payCombsSecond(String speciesUid, long amount) {
        final List<ItemStack> products = pe$products(speciesUid);
        if (products == null) return PE_BEE_STATUS_NO_PRODUCT;
        if (amount <= 0L) return PE_BEE_STATUS_OK;
        if (pe$host == null) return PE_BEE_STATUS_OUTPUT_REFUSED;
        for (int index = 0; index < products.size(); index++) {
            final ItemStack product = products.get(index);
            if (product == null || product.getItem() == null) continue;
            if (!pe$host.pe$storeAmplified(product, amount)) return PE_BEE_STATUS_OUTPUT_REFUSED;
        }
        return PE_BEE_STATUS_OK;
    }

    /**
     * Offers one product to this block's ME output: probe, then commit, with its own copy each time
     * ({@link MTEHatchDaisyFieldPort}'s idiom, and the same pass through {@code pe$spectralAmount} the other ports make).
     */
    private boolean pe$emit(ItemStack output) {
        if (output == null || output.stackSize <= 0 || pe$host == null) return false;
        final int amount = pe$host.pe$spectralAmount(output, output.stackSize);
        if (amount <= 0) return false;
        final ItemStack probe = output.copy();
        probe.stackSize = amount;
        if (!pe$host.storePartial(probe, true)) return false;
        final ItemStack commit = output.copy();
        commit.stackSize = amount;
        return pe$host.storePartial(commit, false);
    }

    // ---------------------------------------------------------------- the genome of the conjured bee

    /**
     * One trait row's allele pair out of the two inputs, per that row's six-state selection (D8).
     *
     * <p>States: {@code 0} A as it is, {@code 1} B as it is, {@code 2} A's expressed allele twice, {@code 3} A's hidden
     * allele twice, {@code 4} B's expressed allele twice, {@code 5} B's hidden allele twice.</p>
     *
     * <p>Rows 1-12 only. Row 0 owns a seventh state and picks the <i>species</i> rather than an allele pair, so
     * {@link #pe$onEquivalize} resolves it itself (D11); that sixth state would mean nothing here and this method answers
     * {@code null} for it.</p>
     *
     * @return {@code null} when the state names an allele that parent does not carry, which the caller reports instead of
     *         building a bee with a null slot
     */
    private List<String> pe$resolvedPair(int row, ItemStack first, ItemStack second) {
        final int chromosome = PE_ROW_CHROMOSOME[row];
        final int state = pe$selection[row];
        final String primary;
        final String secondary;
        switch (state) {
            case 0:
                primary = PeBeeLink.pe$activeAllele(first, chromosome);
                secondary = PeBeeLink.pe$inactiveAllele(first, chromosome);
                break;
            case 1:
                primary = PeBeeLink.pe$activeAllele(second, chromosome);
                secondary = PeBeeLink.pe$inactiveAllele(second, chromosome);
                break;
            case 2:
                primary = PeBeeLink.pe$activeAllele(first, chromosome);
                secondary = primary;
                break;
            case 3:
                primary = PeBeeLink.pe$inactiveAllele(first, chromosome);
                secondary = primary;
                break;
            case 4:
                primary = PeBeeLink.pe$activeAllele(second, chromosome);
                secondary = primary;
                break;
            case 5:
                primary = PeBeeLink.pe$inactiveAllele(second, chromosome);
                secondary = primary;
                break;
            default:
                return null;
        }
        if (primary == null) return null;
        final List<String> pair = new ArrayList<>(2);
        pair.add(primary);
        // 隐性等位基因读不到时按纯合填：pe$buildBee 要的是"两条都有"，一对里缺一条等于纯合。
        pair.add(secondary == null ? primary : secondary);
        return pair;
    }

    /** A pure pair of one allele UID, the shape every picker writes. */
    private static List<String> pe$purePair(String alleleUid) {
        final List<String> pair = new ArrayList<>(2);
        pair.add(alleleUid);
        pair.add(alleleUid);
        return pair;
    }

    /** The deprecated HUMIDITY chromosome copied off one parent (A10), or {@code null} when it cannot be read. */
    private List<String> pe$humidityPair(ItemStack parent) {
        final String active = PeBeeLink.pe$activeAllele(parent, PE_CHROMOSOME_HUMIDITY);
        if (active == null) return null;
        final String hidden = PeBeeLink.pe$inactiveAllele(parent, PE_CHROMOSOME_HUMIDITY);
        final List<String> pair = new ArrayList<>(2);
        pair.add(active);
        pair.add(hidden == null ? active : hidden);
        return pair;
    }

    // ---------------------------------------------------------------- stored state across a reload

    /**
     * Writes this port's scalars into the tag the block already owns for it: the block writes the slots
     * ({@code pe$saveSlots}) and this call adds the panel state, so one compound holds one port.
     */
    public final void pe$writeState(NBTTagCompound tag) {
        if (tag == null) return;
        tag.setByte(PE_NBT_TAB, (byte) pe$opTab);
        tag.setIntArray(PE_NBT_SELECTION, pe$selection.clone());
        tag.setIntArray(PE_NBT_ALLELES, pe$alleleIndex.clone());
        tag.setByte(PE_NBT_BEE_TYPE, (byte) pe$beeTypeChoice);
        tag.setInteger(PE_NBT_GATE, pe$cooldownTicks);
        tag.setInteger(PE_NBT_CROSS, pe$crossIndex);
        tag.setInteger(PE_NBT_STATUS, pe$statusCode);
    }

    /**
     * Reads them back, clamping every one into the range this build can produce: an absent key is every save written
     * before this row existed and reads as the constructor's default, and a save from a build with more tabs, states or
     * pickers cannot put this one out of range.
     */
    public final void pe$readState(NBTTagCompound tag) {
        if (tag == null) return;
        pe$opTab = pe$clamp(tag.getByte(PE_NBT_TAB), 0, PE_TAB_COUNT - 1);
        pe$beeTypeChoice = pe$clamp(tag.getByte(PE_NBT_BEE_TYPE), PeBeeLink.PE_TYPE_DRONE,
            PeBeeLink.PE_TYPE_PRINCESS);
        // Clamped to the length this build arms, not just floored: a hand-edited save carrying 2e9 would lock the red
        // nest for three and a half years of ticks and no button clears it (P7). The load is the last place that can refuse
        // it, the same discipline the other ports' own counters are read with.
        pe$cooldownTicks = pe$clamp(tag.getInteger(PE_NBT_GATE), 0, PE_GATE_TICKS);
        // The candidate list this indexes is not readable here (slot A and B may not be loaded into this build yet), so the
        // load only bounds it to the range any candidate list can have; the exact clamp happens later, against the pair's
        // own list: on the tab-2 read that hands the list to the panel (pe$crossResults) and on every press of the picker
        // (pe$onCross), which is what a shrunk list needs.
        pe$crossIndex = pe$clamp(tag.getInteger(PE_NBT_CROSS), 0, PE_CROSS_MAX - 1);
        pe$statusCode = Math.max(PE_BEE_STATUS_IDLE, tag.getInteger(PE_NBT_STATUS));
        final int[] selection = tag.getIntArray(PE_NBT_SELECTION);
        for (int row = 0; row < pe$selection.length; row++) {
            pe$selection[row] = row < selection.length ? pe$clamp(selection[row], 0, pe$stateCount(row) - 1) : 0;
        }
        final int[] alleles = tag.getIntArray(PE_NBT_ALLELES);
        for (int row = 0; row < pe$alleleIndex.length; row++) {
            pe$alleleIndex[row] = pe$savedPick(row, row < alleles.length ? alleles[row] : -1);
        }
    }

    /**
     * One saved picker index, bounded at both ends against the allele list this build can actually show for that row.
     *
     * <p><b>Why the load has to bound the top as well.</b> {@link #pe$onAllele} wraps a press into the live list, so the
     * page itself can only ever write an index that exists - but a save carries whatever an older build, a pack without
     * Forestry, or a hand-edited NBT wrote, and {@link #pe$alleleNameAt} prints the pick as {@code #n} without asking the
     * list first. A pick of 13 against a nine-entry chromosome therefore survived the load and read as {@code #13} for a
     * list with no thirteenth entry, a number no press could ever produce again. The first version floored it at -1 and
     * stopped there; the ceiling belongs here, against the very {@link PeBeeLink#pe$allelesOf(int)} the page renders.</p>
     *
     * <p><b>An unreadable list answers -1 rather than keeping the saved number.</b> No allele list means Forestry is absent
     * or this row's chromosome is outside the karyotype; every name and every effect this port can answer is {@code null}
     * then, so a kept index would be the one pick the page could not even describe.</p>
     */
    private int pe$savedPick(int row, int saved) {
        if (saved < 0) return -1;
        final List<String> alleles = PeBeeLink.pe$allelesOf(PE_ROW_CHROMOSOME[row + 1]);
        return alleles.isEmpty() ? -1 : Math.min(saved, alleles.size() - 1);
    }

    // ---------------------------------------------------------------- HatchPort

    /**
     * A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort});
     * the switch is the block's, never this port's own field.
     */
    @Override
    public boolean functional() {
        return pe$host != null && pe$host.pe$roleEnabled(role());
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public abstract MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity);

    // ---------------------------------------------------------------- the block's own world and rows

    private IGregTechTileEntity pe$base() {
        return pe$host == null ? null : pe$host.getBaseMetaTileEntity();
    }

    /** This block's world, its tile view and the save's population record; {@code null} while the block is not in a server world. */
    private Nest pe$nest() {
        final IGregTechTileEntity base = pe$base();
        final World world = base == null ? null : base.getWorld();
        if (!(world instanceof WorldServer)) return null;
        final PeBeeWorldData data = PeBeeWorldData.pe$get((WorldServer) world);
        if (data == null) return null;
        final Nest nest = new Nest();
        nest.world = (WorldServer) world;
        nest.base = base;
        nest.data = data;
        return nest;
    }

    /** This block's three stored rows, or three nulls while no world is loaded. */
    private String[] pe$storedRows() {
        final Nest nest = pe$nest();
        if (nest == null) return new String[PE_SPECIES_ROWS];
        return nest.data.pe$rows(
            nest.world.provider.dimensionId,
            nest.base.getXCoord(),
            nest.base.getYCoord(),
            nest.base.getZCoord());
    }

    /** One of the three rows as {@code [uid, male, female, frozen]}, or {@code null} when nothing is stored for it. */
    private String[] pe$rowOf(int row) {
        if (row < 0 || row >= PE_SPECIES_ROWS) return null;
        return pe$fields(pe$storedRows()[row]);
    }

    private boolean pe$deposit(String speciesUid, long male, long female) {
        final Nest nest = pe$nest();
        return nest != null && nest.data.pe$deposit(
            nest.world.provider.dimensionId,
            nest.base.getXCoord(),
            nest.base.getYCoord(),
            nest.base.getZCoord(),
            speciesUid,
            male,
            female);
    }

    private boolean pe$setFrozen(String speciesUid, boolean frozen) {
        final Nest nest = pe$nest();
        if (nest == null || speciesUid == null) return false;
        nest.data.pe$setFrozen(
            nest.world.provider.dimensionId,
            nest.base.getXCoord(),
            nest.base.getYCoord(),
            nest.base.getZCoord(),
            speciesUid,
            frozen);
        return true;
    }

    private boolean pe$removeSpecies(String speciesUid) {
        final Nest nest = pe$nest();
        if (nest == null || speciesUid == null) return false;
        nest.data.pe$removeSpecies(
            nest.world.provider.dimensionId,
            nest.base.getXCoord(),
            nest.base.getYCoord(),
            nest.base.getZCoord(),
            speciesUid);
        return true;
    }

    /**
     * Charges one batched press of an EMC-priced action to the block owner's transmutation EMC (A9), through the same
     * channel role 31 uses ({@code MTEHatchQuantumEmitterPort#pe$settle}): a block with no owner UUID has no account to
     * bill, and a debit that fails is a refusal - never a free copy and never a half charge.
     */
    private boolean pe$payEmc(double amount) {
        final UUID owner = pe$owner();
        return owner != null && NetworkEmcHelper.deductNetworkEMC(owner.toString(), amount);
    }

    /**
     * The owner's transmutation balance as it stands, read once per press.
     *
     * <p>The batched price has to be decided before the one debit is made, because asking the network for a balance per
     * bee would put a loop of calls behind a single click. Both this read and that debit are the offline-capable helpers
     * the rest of the block already uses, so a bee nest left running with its owner logged out still prices the press
     * from the account it will charge.</p>
     */
    private double pe$balance() {
        final UUID owner = pe$owner();
        return owner == null ? 0.0D : NetworkEmcHelper.getNetworkEMC(owner.toString());
    }

    /** The account every EMC-priced action bills; {@code null} while this block is unowned, which bills nobody. */
    private UUID pe$owner() {
        final IGregTechTileEntity base = pe$base();
        return base == null ? null : base.getOwnerUuid();
    }

    // ---------------------------------------------------------------- the small shared helpers

    private ItemStack pe$stack(int slot) {
        if (mInventory == null || slot < 0 || slot >= mInventory.length) return null;
        return mInventory[slot];
    }

    /** The stack in {@code slot} when it is a bee with a genome, {@code null} otherwise (including for anything else). */
    private ItemStack pe$bee(int slot) {
        final ItemStack stack = pe$stack(slot);
        return PeBeeLink.pe$isBee(stack) ? stack : null;
    }

    /**
     * How many bees a slot counts as, which is at least one: a slot still holding a stack at size 0 carries a bee the
     * player can see, and a kill that paid for none of it while clearing the slot would destroy that bee. The same clamp
     * {@code pe$stacked} makes for the send button, for the same reason.
     */
    private static long pe$bees(ItemStack stack) {
        return stack == null ? 0L : Math.max(1, stack.stackSize);
    }

    /**
     * How many bees of {@code source}'s kind the destination slot can still take, before the press is abandoned.
     *
     * <p>An empty slot takes a whole stack; a slot already holding that same bee takes what its own maximum stack size
     * still leaves, which is what keeps this press from overwriting the bees an earlier one put there; anything else
     * takes none and the press answers {@code OUTPUT_BUSY} exactly as the single-copy version did. Sameness is
     * {@link ItemHelper#areItemStacksEqual} - item, damage and the whole tag compound - because the genome is that tag,
     * and two bees whose genomes differ must not merge into one stack.</p>
     */
    private int pe$dupeRoom(int slot, ItemStack source) {
        final ItemStack there = pe$stack(slot);
        final int max = Math.max(1, source.getMaxStackSize());
        if (there == null) return max;
        return ItemHelper.areItemStacksEqual(source, there) ? max - there.stackSize : 0;
    }

    /**
     * One slot's credit for {@code pe$onSend}: the nest's per-bee amount, multiplied by every bee in the stack.
     *
     * <p>A slot is not a bee. Reading the amount once per slot and then clearing the stack is the report that opened this
     * change - 64 drones credited as one male - so the amount has to be read per bee and then scaled. The multiply
     * saturates instead of wrapping, because a wrapped product is a negative rate the panel would subtract from a nest: a
     * loss that reads like a comb-payout bug rather than a counting one. The size is clamped to at least one for the
     * inventory slot that still holds a stack at size 0 - that slot carries a bee the player can see, and crediting
     * nothing for it while the stack is cleared would lose it.</p>
     */
    private static long[] pe$stacked(long[] perBee, int bees) {
        final long count = Math.max(1, bees);
        final long[] stacked = new long[perBee.length];
        for (int column = 0; column < perBee.length; column++) {
            stacked[column] = pe$mulSat(perBee[column], count);
        }
        return stacked;
    }

    /**
     * {@code left * right}, saturated at {@link Long#MAX_VALUE}.
     *
     * <p>{@link PeBeeSwarm} multiplies the same way for the same reason - a count above the {@code long} range must answer
     * "astronomically large", never "-4611686018427387904" - but its helper is private and that class is frozen for this
     * change, so the port carries the same guard order and therefore the same answer
     * ({@code PeBeeSwarm.java:138-141}).</p>
     */
    private static long pe$mulSat(long left, long right) {
        if (left <= 0L || right <= 0L) return 0L;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    /**
     * Exactly {@code count} bees leave {@code slot}, in one write: the size drops by that many, and the slot is emptied
     * only when that many were all it had left.
     *
     * <p>A press pays for a number of pairs, so it may take exactly that many bees out of each slot and no more - the
     * larger of the two stacks keeps its surplus instead of being destroyed unpaid, which a whole-slot write would do and
     * a one-bee step could not express at all. Emptying the slot when the count reaches the size is the same write the
     * old {@code mInventory[slot] = null} did, which is why a one-bee press behaves unchanged.</p>
     */
    private void pe$consume(int slot, long count) {
        final ItemStack stack = pe$stack(slot);
        if (stack == null || count <= 0L) return;
        if (stack.stackSize <= count) {
            mInventory[slot] = null;
            return;
        }
        stack.stackSize -= (int) count;
    }

    /** One row of {@code PeBeeWorldData#pe$rows} split into {@code [uid, male, female, frozen]}, or {@code null}. */
    private static String[] pe$fields(String row) {
        if (row == null || row.isEmpty()) return null;
        final String[] parts = row.split("\\|");
        return parts.length < 4 ? null : parts;
    }

    private static long pe$parse(String text, long fallback) {
        if (text == null) return fallback;
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException unreadable) {
            return fallback;
        }
    }

    private static int pe$clamp(int value, int min, int max) {
        return value < min ? min : value > max ? max : value;
    }

    /**
     * The pan nest's candidates: every result the mutation table lists for the two bees in slots A and B, sorted by UID
     * (D14), and nothing at all on the red nest, whose answer is a draw rather than a choice.
     *
     * <p>Conditions are ignored here on purpose: this list is what the <b>player</b> sees on the pan nest, which has no
     * slot D and therefore ignores resource conditions everywhere (D12).</p>
     */
    private List<String> pe$crossCandidates() {
        if (!pe$celestial()) return Collections.emptyList();
        return PeBeeLink.pe$mutationResults(pe$bee(PE_SLOT_A), pe$bee(PE_SLOT_B), null, true);
    }

    /** {@code index} forced into a list of {@code size} entries; 0 for an empty one, so no read is ever out of range. */
    private static int pe$clampCross(int index, int size) {
        if (size <= 0) return 0;
        return pe$clamp(index, 0, size - 1);
    }

    /** The block's own nest: the world the record lives in, the tile view the coordinates come from, the record itself. */
    private static final class Nest {
        WorldServer world;
        IGregTechTileEntity base;
        PeBeeWorldData data;
    }
}
