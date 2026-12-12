package moze_intel.projecte.integration.gt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.oredict.OreDictionary;

import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.storage.data.IAEItemStack;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;

/**
 * <b>Role 54's infusion altar</b> ({@link HatchRole#INFUSION_MATRIX_CELESTIAL}): the runic matrix, the stone it stands on,
 * the pedestals it draws from and the essentia it bills to the ME network, modelled on {@link MTEHatchThaumcraftArcanePort}.
 *
 * <p><b>The page in one line.</b> Slots {@code 0..8} are the <b>structure</b> - the runic matrix
 * ({@link PeInfusionMatrixCore#MATRIX_SLOT}), four arcane stone blocks ({@code 1..4}) and four arcane stone bricks
 * ({@code 5..8}); slots {@link #PE_PEDESTAL_SLOT} and {@link #PE_STABILISER_SLOT} are the two <b>absorption slots</b> of
 * the two counters; the {@link #PE_PAGES} pages of a 3x9 pattern grid follow at {@link #PE_PATTERN_START}, because AE2 must
 * have somewhere to hold the encoded patterns this port advertises. The counters themselves - the arcane pedestals and the
 * stabilisers - are numbers on this port, bounded by {@link PeInfusionMatrixCore#PEDESTALS_MAX} and
 * {@link PeInfusionMatrixCore#STABILISERS_MAX} and <b>never lowered by anything</b>.</p>
 *
 * <p><b>How a counter goes up, in two routes and one rule.</b> A right click ({@link #pe$insert(EntityPlayer)}) counts the
 * held stack directly. Anything that lands in an absorption slot - a GUI click, a pipe, an AE2 export bus, a saved
 * remainder - is absorbed by {@link #pe$absorbSlots()} the moment it arrives and again once a second: the counter takes
 * {@code min(stack, cap - count)} and <b>the rest stays in the slot</b>, for the player to take back. Nothing is ever
 * destroyed because a counter is full, and nothing already counted can be taken out - the count has no subtraction at
 * all, so the only thing an extraction can return is the unabsorbed remainder.</p>
 *
 * <p><b>Flat patterns, not areas.</b> The five pages are a <em>window</em> and not a partition: pattern {@code i} of the
 * page lives in the absolute slot {@code PE_PATTERN_START + i}, {@code i} in {@code 0..134}, and nothing in this class
 * needs to know which page {@code i} was drawn on. That is the one real difference from role 52
 * ({@link MTEHatchThaumcraftArcanePort}), whose areas each carry their own two header slots and therefore need an
 * {@code areaOfPattern} decode: here the structure header is <b>shared by every page</b> - one matrix, four stones and
 * four bricks serve all 135 patterns - so there is no per-area state to attribute a push to, and {@link #pe$patternSlotOf}
 * answers with the flat slot the pattern really sits in.</p>
 *
 * <p><b>Nothing here imports {@code thaumcraft.common.**}.</b> The structure pieces and the pedestal are recognised by
 * their registry names plus a metadata ({@code blockStoneDevice:2} is the runic matrix, {@code :1} the arcane pedestal,
 * {@code blockCosmeticSolid:6} arcane stone, {@code :7} arcane stone bricks - read off Thaumcraft's own
 * {@code BlockStoneDevice.createTileEntity} and its language file, never guessed); a stabiliser is recognised by the four
 * rules of {@link #pe$isStabiliser(ItemStack)}, and the third of them asks the mod's own
 * {@code thaumcraft.api.crafting.IInfusionStabiliser} <b>by class name</b>, so a build without Thaumcraft answers
 * {@code false} instead of failing to link. The recipes come through {@link PeThaumcraftRecipes}, the essentia through
 * {@link PeEssentiaNetwork} - both pure reflection seams.</p>
 *
 * <p><b>The order of one craft is the acceptance rule of this wave</b> (see {@link #pe$craft}): every read happens first,
 * then every aspect is simulated, then the output is asked for and committed, then the essentia is drawn for real, and
 * only then are the centre and the offerings taken. Nothing before the commit writes anything, so a refusal at any of
 * those points leaves the table, the network and the altar untouched; and after the commit nothing can answer
 * {@code false}, so AE2 can never re-run a craft whose product already landed.</p>
 */
public class MTEHatchInfusionMatrixPort extends MTEHatchInputBus implements HatchPort, ICraftingProvider {

    /** Columns of one ghost pattern page; nine, the width a crafting pattern is laid out in. */
    public static final int PE_PATTERN_COLUMNS = 9;
    /** Rows of one ghost pattern page; three, the same page every other pattern port of this mod lays out. */
    public static final int PE_PATTERN_ROWS = 3;
    /** Pages of pattern grid this row offers: five, the user's ruling for the celestial tier. */
    public static final int PE_PAGES = 5;
    /** Pattern slots of one page: {@code 3 * 9 = 27}. */
    public static final int PE_PATTERN_PAGE_SLOTS = PE_PATTERN_COLUMNS * PE_PATTERN_ROWS;
    /** Pattern slots of the whole row: {@code 27 * 5 = 135}, numbered flat from {@link #PE_PATTERN_START}. */
    public static final int PE_PATTERN_SLOTS = PE_PATTERN_PAGE_SLOTS * PE_PAGES;
    /** The arcane-pedestal <b>absorption slot</b>: what a GUI click or a pipe puts here is counted at once. */
    public static final int PE_PEDESTAL_SLOT = PeInfusionMatrixCore.STRUCTURE_SLOTS;
    /** The stabiliser <b>absorption slot</b>, the second of the two. */
    public static final int PE_STABILISER_SLOT = PE_PEDESTAL_SLOT + 1;
    /** The two absorption slots this row lays out between the story pieces and the patterns. */
    public static final int PE_ABSORB_SLOTS = 2;
    /** First pattern slot; the nine structure pieces and the two absorption slots sit before it, pattern {@code i} is this + i. */
    public static final int PE_PATTERN_START = PeInfusionMatrixCore.STRUCTURE_SLOTS + PE_ABSORB_SLOTS;
    /** Whole inventory: {@code 9 + 2 + 135 = 146}. */
    public static final int PE_INVENTORY_SIZE = PE_PATTERN_START + PE_PATTERN_SLOTS;

    /** Registry name of the block carrying the matrix and the pedestal ({@code ConfigBlocks.blockStoneDevice}). */
    private static final String PE_STONE_DEVICE = "blockStoneDevice";
    /** Registry name of the block carrying both stone pieces ({@code ConfigBlocks.blockCosmeticSolid}). */
    private static final String PE_COSMETIC_SOLID = "blockCosmeticSolid";
    /** Metadata of {@code TileInfusionMatrix} in its block - {@code BlockStoneDevice.createTileEntity}, meta 2. */
    private static final int PE_MATRIX_META = 2;
    /** Metadata of {@code TilePedestal} in the same block - the arcane pedestal, meta 1. */
    private static final int PE_PEDESTAL_META = 1;
    /** Metadata of "Arcane Stone Block" in {@code blockCosmeticSolid}. */
    private static final int PE_STONE_META = 6;
    /** Metadata of "Arcane Stone Bricks" in {@code blockCosmeticSolid}. */
    private static final int PE_BRICK_META = 7;
    /** The ore dictionary entry that makes any item a stabiliser, rule one of {@link #pe$isStabiliser}. */
    public static final String PE_ORE_STABILISER = "peInfusionStabilizer";
    /** The mod's stabiliser interface, matched by class name so this build carries no Thaumcraft dependency for it. */
    private static final String PE_STABILISER_API = "thaumcraft.api.crafting.IInfusionStabiliser";

    /** NBT key of the pedestal counter inside this port's own tag. */
    public static final String NBT_PEDESTALS = "peInfusionPedestals";
    /** NBT key of the stabiliser counter inside the same tag. */
    public static final String NBT_STABILISERS = "peInfusionStabilisers";
    /** NBT key of the last status line inside the same tag. */
    public static final String NBT_STATUS = "peInfusionStatus";

    /** 状态行一行放得下的上限（字符）；超了截断，丢的是尾巴。 */
    private static final int PE_STATUS_MAX = 120;
    /**
     * 计数段的分隔符：面板上其他状态串用的也是这一个字符（{@code PEGTHatchClient.PE_STATUS_JOIN}，U+00B7），
     * 写死成这样就不用为了一个分隔符把那个私有常量扩大成公开的。
     */
    private static final String PE_COUNTER_JOIN = " \u00b7 ";

    /** The block this port belongs to; its active role set decides whether the port does anything. */
    private final MTEHatchProjectEBase pe$host;
    /** Arcane pedestals loaded so far, {@code 0..}{@link PeInfusionMatrixCore#PEDESTALS_MAX}; raised, never lowered. */
    private int pe$pedestals;
    /** Stabilisers loaded so far, {@code 0..}{@link PeInfusionMatrixCore#STABILISERS_MAX}; raised, never lowered. */
    private int pe$stabilisers;
    /** Why the last push (or the last audit) refused, or {@code null}; the status row the block mirrors to its client. */
    private String pe$status;
    /** The slots last announced to the network, aligned by slot; a replaced {@code ItemStack} object is a changed page. */
    private final ItemStack[] pe$announced;
    /** Whether the last announcement saw this role switched on; switching it off has to be announced too. */
    private boolean pe$announcedOn;
    /** The counters last announced; a structure slot does not change when a pedestal is loaded, so they are kept apart. */
    private int pe$announcedPedestals = -1;
    private int pe$announcedStabilisers = -1;
    /** 上一次记下的跳过：同一个槽 + 同一句原因就不重拼字符串（provideCrafting 每次被网络问到都会跑）。 */
    private int pe$skipSlot = -1;
    private String pe$skipText;
    /** {@link #pe$find}'s refusal for the offer it was last asked about, so a refusal needs no second allocation. */
    private String pe$lastRefusal;

    public MTEHatchInfusionMatrixPort(MTEHatchProjectEBase host, int aTier, String[] aDescription) {
        super("pe.thaumcraft.infusion", aTier, PE_INVENTORY_SIZE, aDescription, new ITexture[0][0][0]);
        this.pe$host = host;
        this.pe$announced = new ItemStack[PE_INVENTORY_SIZE];
        // Sorting would compact the structure pieces into the first slots and shuffle every absolute index below.
        this.disableSort = true;
    }

    // ---------------------------------------------------------------- the structure slots

    /** The stack in one absolute slot of this port, or {@code null} for a missing slot. */
    public final ItemStack pe$slot(int slot) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || slot < 0 || slot >= inventory.length) return null;
        return inventory[slot];
    }

    /** Whether slot {@link PeInfusionMatrixCore#MATRIX_SLOT} holds the runic matrix. */
    public final boolean pe$matrixPresent() {
        return pe$isBlock(pe$slot(PeInfusionMatrixCore.MATRIX_SLOT), PE_STONE_DEVICE, PE_MATRIX_META);
    }

    /** How many of the four arcane-stone slots are filled, {@code 0..4}. */
    public final int pe$stoneCount() {
        return pe$countBlocks(PeInfusionMatrixCore.STONE_FIRST, PeInfusionMatrixCore.STONE_SLOTS, PE_COSMETIC_SOLID,
            PE_STONE_META);
    }

    /** How many of the four arcane-brick slots are filled, {@code 0..4}. */
    public final int pe$brickCount() {
        return pe$countBlocks(PeInfusionMatrixCore.BRICK_FIRST, PeInfusionMatrixCore.BRICK_SLOTS, PE_COSMETIC_SOLID,
            PE_BRICK_META);
    }

    private int pe$countBlocks(int first, int count, String blockName, int meta) {
        int filled = 0;
        for (int i = 0; i < count; i++) {
            if (pe$isBlock(pe$slot(first + i), blockName, meta)) filled++;
        }
        return filled;
    }

    /** <b>Which structure piece is missing, or {@code null}</b> - always answered by {@link PeInfusionMatrixCore}. */
    public final String pe$structureProblem() {
        return PeInfusionMatrixCore.pe$structureProblem(pe$matrixPresent(), pe$stoneCount(), pe$brickCount());
    }

    /** Whether the altar is complete: matrix, four stones and four bricks. */
    public final boolean pe$structureReady() {
        return pe$structureProblem() == null;
    }

    // ---------------------------------------------------------------- the two counters

    /** The pedestal counter, {@code 0..49}. */
    public final int pe$pedestals() {
        return pe$pedestals;
    }

    /** The stabiliser counter, {@code 0..1024}. */
    public final int pe$stabilisers() {
        return pe$stabilisers;
    }

    /** The stability those stabilisers are worth, in tenths of one unit. */
    public final int pe$stabilityTenths() {
        return PeInfusionMatrixCore.pe$stabilityTenths(pe$stabilisers);
    }

    /** The stability as one decimal, for the status row and the tooltip. */
    public final String pe$stabilityText() {
        return PeInfusionMatrixCore.pe$tenthsText(pe$stabilityTenths());
    }

    /**
     * <b>Loads held pedestals or stabilisers into the counters - the one and only way either number goes up.</b> The
     * click is the route: this wave ships no window for this row (the port and the wiring land here, the GUI next), so
     * "hold it and right click" is how the altar is built up. Whatever the counter has no room for stays in the hand;
     * a full counter is reported and nothing is taken.
     */
    public final boolean pe$insert(EntityPlayer player) {
        if (player == null || player.inventory == null) return false;
        final ItemStack held = player.inventory.getCurrentItem();
        if (held == null || held.stackSize <= 0) return false;
        final boolean pedestal = pe$isPedestal(held);
        if (!pedestal && !pe$isStabiliser(held)) return false;
        // 行关掉时这一下不吞:点击还要落到角色面板上。
        if (!functional()) return false;
        final int cap = pedestal ? PeInfusionMatrixCore.PEDESTALS_MAX : PeInfusionMatrixCore.STABILISERS_MAX;
        final int current = pedestal ? pe$pedestals : pe$stabilisers;
        final int room = cap - current;
        if (room <= 0) {
            // 满格:点击被这一行吃掉,但一件也不拿走——"只进不出"也包括"进不去时什么都不发生"。
            pe$note(pedestal ? "pedestals full" : "stabilisers full", false);
            return true;
        }
        final int moved = Math.min(room, held.stackSize);
        if (pedestal) {
            pe$pedestals = PeInfusionMatrixCore.pe$add(pe$pedestals, moved, PeInfusionMatrixCore.PEDESTALS_MAX);
        } else {
            pe$stabilisers = PeInfusionMatrixCore.pe$add(pe$stabilisers, moved,
                PeInfusionMatrixCore.STABILISERS_MAX);
        }
        player.inventory.decrStackSize(player.inventory.currentItem, moved);
        pe$clear();
        return true;
    }

    // ---------------------------------------------------------------- what counts as what

    /** Whether this stack is an arcane pedestal: the item of {@code blockStoneDevice} meta {@code 1}. */
    public static boolean pe$isPedestal(ItemStack stack) {
        return pe$isBlock(stack, PE_STONE_DEVICE, PE_PEDESTAL_META);
    }

    /** Whether this stack is the runic matrix: the item of {@code blockStoneDevice} meta {@code 2}. */
    public static boolean pe$isMatrix(ItemStack stack) {
        return pe$isBlock(stack, PE_STONE_DEVICE, PE_MATRIX_META);
    }

    /** Whether this stack is an arcane stone block: the item of {@code blockCosmeticSolid} meta {@code 6}. */
    public static boolean pe$isArcaneStone(ItemStack stack) {
        return pe$isBlock(stack, PE_COSMETIC_SOLID, PE_STONE_META);
    }

    /** Whether this stack is an arcane stone brick: the item of {@code blockCosmeticSolid} meta {@code 7}. */
    public static boolean pe$isArcaneBrick(ItemStack stack) {
        return pe$isBlock(stack, PE_COSMETIC_SOLID, PE_BRICK_META);
    }

    /**
     * <b>Whether this stack can be loaded as a stabiliser - the four rules of this wave, in one method.</b>
     * <ol>
     * <li>it carries the ore dictionary entry {@code peInfusionStabilizer} ({@link #PE_ORE_STABILISER});</li>
     * <li>or its registry name is on this mod's own whitelist ({@code gt_hatch.cfg}'s
     * {@code infusionStabilisers}, empty by default - see {@link GTHatchConfig#pe$infusionStabilisers()});</li>
     * <li>or the block it places implements the mod's {@code IInfusionStabiliser} - the class <b>name</b> is asked, so no
     * Thaumcraft type is linked into this class and a missing mod is simply a {@code false};</li>
     * <li>or it is the vanilla head ({@code Blocks.skull}), which the mod itself counts without asking any interface
     * ({@code TileInfusionMatrix} :657 compares the block against {@code Blocks.skull} before the interface test).</li>
     * </ol>
     */
    public static boolean pe$isStabiliser(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return false;
        if (pe$hasOre(stack, PE_ORE_STABILISER)) return true;
        if (pe$isWhitelisted(stack)) return true;
        final Block block = Block.getBlockFromItem(stack.getItem());
        if (block != null && block != Blocks.air && pe$implementsStabiliserApi(block)) return true;
        return block == Blocks.skull || stack.getItem() == Item.getItemFromBlock(Blocks.skull);
    }

    private static boolean pe$hasOre(ItemStack stack, String ore) {
        try {
            if (!OreDictionary.doesOreNameExist(ore)) return false;
            final int wanted = OreDictionary.getOreID(ore);
            if (wanted < 0) return false;
            final int[] ids = OreDictionary.getOreIDs(stack);
            if (ids == null) return false;
            for (int i = 0; i < ids.length; i++) {
                if (ids[i] == wanted) return true;
            }
            return false;
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.infusion.ore", t);
            return false;
        }
    }

    private static boolean pe$isWhitelisted(ItemStack stack) {
        final Set<String> names = GTHatchConfig.pe$infusionStabilisers();
        if (names.isEmpty() || stack.getItem() == null) return false;
        final String item = pe$itemName(stack.getItem());
        final String block = pe$blockName(Block.getBlockFromItem(stack.getItem()));
        return pe$listed(names, item) || pe$listed(names, block);
    }

    private static boolean pe$listed(Set<String> names, String name) {
        if (name == null || name.isEmpty()) return false;
        final String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (names.contains(lower)) return true;
        final int colon = lower.indexOf(':');
        return colon >= 0 && names.contains(lower.substring(colon + 1));
    }

    /** The mod's stabiliser interface, resolved once and answered {@code false} whenever it cannot be resolved. */
    private static boolean pe$implementsStabiliserApi(Object block) {
        try {
            Class<?> api = PE_STABILISER_API_CACHE;
            if (api == null) {
                api = Class.forName(PE_STABILISER_API, false, MTEHatchInfusionMatrixPort.class.getClassLoader());
                PE_STABILISER_API_CACHE = api;
            }
            return api.isAssignableFrom(block.getClass());
        } catch (Throwable absent) {
            return false;
        }
    }

    /** Cached {@link #PE_STABILISER_API}; {@code null} until the first successful resolve. */
    private static volatile Class<?> PE_STABILISER_API_CACHE;

    /** Whether a stack is the block item of {@code blockName} at {@code meta}; registry names compare case-insensitively. */
    private static boolean pe$isBlock(ItemStack stack, String blockName, int meta) {
        if (stack == null || stack.getItem() == null) return false;
        if (stack.getItemDamage() != meta) return false;
        final Block block = Block.getBlockFromItem(stack.getItem());
        if (block == null || block == Blocks.air) return false;
        final String name = pe$blockName(block);
        if (name.isEmpty()) return false;
        if (pe$sameName(name, blockName)) return true;
        // 方块物品与方块同名注册,这里再问一次物品:一个改过注册名的整合包仍能对上。
        return pe$sameName(pe$itemName(stack.getItem()), blockName);
    }

    private static boolean pe$sameName(String live, String wanted) {
        if (live == null || live.isEmpty()) return false;
        final String a = live.toLowerCase(java.util.Locale.ROOT);
        final String b = wanted.toLowerCase(java.util.Locale.ROOT);
        if (a.equals(b)) return true;
        final int colon = a.indexOf(':');
        return colon >= 0 && a.substring(colon + 1).equals(b);
    }

    private static String pe$blockName(Block block) {
        if (block == null || block == Blocks.air) return "";
        final String name = Block.blockRegistry.getNameForObject(block);
        return name == null ? "" : name;
    }

    private static String pe$itemName(Item item) {
        if (item == null) return "";
        final String name = Item.itemRegistry.getNameForObject(item);
        return name == null ? "" : name;
    }

    // ---------------------------------------------------------------- the slot gate

    /** The gate on every slot; see {@link MTEHatchThaumcraftArcanePort#setInventorySlotContents} for the reasoning. */
    @Override
    public void setInventorySlotContents(int aIndex, ItemStack aStack) {
        if (aStack != null && !pe$accepts(aIndex, aStack)) return;
        super.setInventorySlotContents(aIndex, aStack);
        // 放下即吸收:能吞的那部分当场进计数,吞不下的留在槽里(见 pe$absorbOne)。行关着时不吸:物品在槽里等着,
        // 与每秒那一趟(pe$absorbSlots)同一条规定——关掉的行不会把东西吞进一个谁也看不见的计数里。
        if (pe$isAbsorbSlot(aIndex) && functional()) pe$absorbOne(aIndex);
    }

    /** Whether a slot is one of the two absorption slots; the one place that question is answered. */
    public static boolean pe$isAbsorbSlot(int index) {
        return index == PE_PEDESTAL_SLOT || index == PE_STABILISER_SLOT;
    }

    /**
     * <b>Whether the unabsorbed remainder may be taken back out.</b> The two absorption slots are the one part of this page a
     * player is allowed to empty, because a full counter parks the overflow there; every other slot (structure pieces,
     * patterns) is a declaration this port owns, and the counters themselves are unreachable - they are numbers, not stacks.
     */
    @Override
    public boolean allowPullStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        return aStack != null && pe$isAbsorbSlot(aIndex);
    }

    /** The second extraction hook of the same rule (see {@link #allowPullStack}); nothing but the remainder leaves. */
    @Override
    public boolean canExtractItem(int aIndex, ItemStack aItemStack, int aSide) {
        return aItemStack != null && pe$isAbsorbSlot(aIndex);
    }

    /** The face path of the same gate; the parent still has the last word (front face, circuit slot, recipe filter). */
    @Override
    public boolean allowPutStack(IGregTechTileEntity aBaseMetaTileEntity, int aIndex, ForgeDirection side,
        ItemStack aStack) {
        if (aStack == null || !pe$accepts(aIndex, aStack)) return false;
        return super.allowPutStack(aBaseMetaTileEntity, aIndex, side, aStack);
    }

    /**
     * Whether {@code stack} belongs in one absolute slot: a structure slot takes its own structure piece and nothing else,
     * and the pattern area takes encoded patterns only. Public because the port refuses here and any window this row
     * gains later asks the same question before vanilla's click can take the stack out of the player's hand.
     */
    public boolean pe$accepts(int index, ItemStack stack) {
        if (stack == null || index < 0 || index >= PE_INVENTORY_SIZE) return false;
        if (index >= PE_PATTERN_START) return stack.getItem() instanceof ICraftingPatternItem;
        if (index == PE_PEDESTAL_SLOT) return pe$isPedestal(stack);
        if (index == PE_STABILISER_SLOT) return pe$isStabiliser(stack);
        if (index == PeInfusionMatrixCore.MATRIX_SLOT) return pe$isMatrix(stack);
        if (index < PeInfusionMatrixCore.BRICK_FIRST) return pe$isArcaneStone(stack);
        return pe$isArcaneBrick(stack);
    }

    // ---------------------------------------------------------------- the two absorption slots

    /** The counter an absorption slot feeds. */
    private int pe$absorbCount(int slot) {
        return slot == PE_PEDESTAL_SLOT ? pe$pedestals : pe$stabilisers;
    }

    /** The cap of the counter an absorption slot feeds. */
    private int pe$absorbCap(int slot) {
        return slot == PE_PEDESTAL_SLOT ? PeInfusionMatrixCore.PEDESTALS_MAX : PeInfusionMatrixCore.STABILISERS_MAX;
    }

    /**
     * <b>Takes what one absorption slot's counter still has room for, and leaves every other item where it is.</b> The split
     * is {@link PeInfusionMatrixCore#pe$absorb(int, int, int)}'s answer - nothing is decided here - and the three outcomes
     * are: nothing to do, the counter filled up (the rest <b>stays in the slot</b>), or the slot is empty again. The write
     * of the remainder goes through {@code super} so this method never re-enters its own arrival hook.
     */
    private boolean pe$absorbOne(int slot) {
        final ItemStack there = pe$slot(slot);
        if (there == null || there.stackSize <= 0) return false;
        final int[] plan = PeInfusionMatrixCore.pe$absorb(pe$absorbCount(slot), pe$absorbCap(slot), there.stackSize);
        if (plan[0] <= 0) return false;
        if (slot == PE_PEDESTAL_SLOT) {
            pe$pedestals = PeInfusionMatrixCore.pe$add(pe$pedestals, plan[0], PeInfusionMatrixCore.PEDESTALS_MAX);
        } else {
            pe$stabilisers = PeInfusionMatrixCore.pe$add(pe$stabilisers, plan[0], PeInfusionMatrixCore.STABILISERS_MAX);
        }
        if (plan[1] <= 0) {
            super.setInventorySlotContents(slot, null);
        } else {
            there.stackSize = plan[1];   // 余量留在槽里,等玩家取回:计数满不是销毁物品的理由
        }
        return true;
    }

    /**
     * One absorption pass over both slots, {@code true} when either counter moved. Called by anything that put an item in
     * one of them (the arrival hook) and by the block's once-a-second call into this port (see
     * {@link #pe$patternsChanged()}), so a remainder parked by a full counter is retried on the next second and never
     * forgotten. A row that is switched off absorbs nothing: the item waits in the slot instead of vanishing into a
     * counter nobody can see.
     */
    public final boolean pe$absorbSlots() {
        if (!functional()) return false;
        final boolean pedestal = pe$absorbOne(PE_PEDESTAL_SLOT);
        final boolean stabiliser = pe$absorbOne(PE_STABILISER_SLOT);
        return pedestal || stabiliser;
    }

    // ---------------------------------------------------------------- AE2 crafting provider

    /**
     * <b>Advertises only patterns this altar can really settle</b> - the gate that keeps AE2 from scheduling a job the
     * port would refuse forever. A pattern is announced when, and only when, all four hold (and every other one is skipped
     * with its reason in {@link #pe$lastSkip()}):
     * <ol>
     * <li>the structure is complete - matrix, four stones, four bricks ({@link #pe$structureProblem()});</li>
     * <li>its declared centre has infusion rows at all ({@link PeThaumcraftRecipes#pe$infusionFor(net.minecraft.item.ItemStack)});</li>
     * <li>one of those rows takes its declared offerings ({@link PeThaumcraftRecipes.InfusionRow#componentsMatch(java.util.List)})
     * and its instability fits the current stability ({@link PeInfusionMatrixCore#pe$stable(int, int)});</li>
     * <li>the pedestal counter covers the number of declared offerings.</li>
     * </ol>
     */
    @Override
    public void provideCrafting(ICraftingProviderHelper craftingTracker) {
        if (!functional() || craftingTracker == null) return;
        final ItemStack[] inventory = mInventory;
        if (inventory == null) return;
        final World world = pe$world();
        if (world == null) return;
        // 一个范围扫到底:五页样板是扁平编号(PE_PATTERN_START + 0..134),页只是窗口。结构件的三问在 pe$unservable 里只判一次,
        // 每一格样板仍各自判一次(中心物/祭品/基座数各页可以完全不同)。
        final int size = Math.min(PE_INVENTORY_SIZE, inventory.length);
        for (int slot = PE_PATTERN_START; slot < size; slot++) {
            final ItemStack pattern = inventory[slot];
            if (pattern == null || !(pattern.getItem() instanceof ICraftingPatternItem)) continue;
            try {
                final ICraftingPatternDetails details = ((ICraftingPatternItem) pattern.getItem())
                    .getPatternForItem(pattern, world);
                final String why = pe$unservable(details);
                if (why != null) {
                    pe$noteSkip(slot, why);
                    continue;
                }
                craftingTracker.addCraftingOption(this, details);
            } catch (Throwable t) {
                PEDiagnostics.note("pe.thaumcraft.infusion.provide", t);
            }
        }
    }

    /**
     * The ME crafting CPU's push. The pattern must be one this port holds (its absolute slot decides), and everything
     * after that is {@link #pe$craft}: {@code false} is "try me again", so AE2 restores the crafting table into the CPU
     * rather than losing the task.
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting table) {
        if (!functional() || pe$host == null || details == null || table == null) return false;
        if (pe$patternSlotOf(details) < 0) return false;
        try {
            return pe$craft(details, table);
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.infusion.push", t);
            return false;
        }
    }

    /** Never busy: a push is settled inside {@link #pushPattern}, so no batch is ever in flight to collide with. */
    @Override
    public boolean isBusy() {
        return false;
    }

    /**
     * Whether what the network should see differs from what it was last told, and records the new state. Called by the
     * block once a second; a {@code true} makes it post one {@code MENetworkCraftingPatternChange}. The role bit, the nine
     * structure slots, the two absorption slots and both counters are part of the answer, because any of them can make an
     * announced pattern unservable. It is also this port's only clock, so the absorption retry rides it.
     */
    public final boolean pe$patternsChanged() {
        // 这一秒一次的回调是本端口唯一的节拍(方块每逢 %20 调它):两个吸收槽里被上限挡下的余量在这里继续吸收。
        final boolean absorbed = pe$absorbSlots();
        final boolean on = functional();
        boolean changed = absorbed || on != pe$announcedOn;
        pe$announcedOn = on;
        final ItemStack[] inventory = mInventory;
        for (int i = 0; i < pe$announced.length; i++) {
            final ItemStack now = on && inventory != null && i < inventory.length ? inventory[i] : null;
            if (now != pe$announced[i]) {
                pe$announced[i] = now;
                changed = true;
            }
        }
        // 计数器不是槽位:装上基座/稳定物必须自己算一次变化,否则结构齐了也不会重新广播。
        if (pe$pedestals != pe$announcedPedestals || pe$stabilisers != pe$announcedStabilisers) changed = true;
        pe$announcedPedestals = pe$pedestals;
        pe$announcedStabilisers = pe$stabilisers;
        return changed;
    }

    /**
     * The absolute pattern slot holding that very pattern, or {@code -1} when this port holds none of it. The scan covers
     * every flat pattern slot of every page ({@code PE_PATTERN_START .. PE_PATTERN_START + 134}), which is what makes a push
     * on page three behave exactly like one on page one - the structure header is shared, so there is nothing else to
     * agree on.
     */
    public final int pe$patternSlotOf(ICraftingPatternDetails details) {
        final ItemStack[] inventory = mInventory;
        if (inventory == null || details == null) return -1;
        final int size = Math.min(PE_INVENTORY_SIZE, inventory.length);
        for (int slot = PE_PATTERN_START; slot < size; slot++) {
            if (pe$holdsPattern(slot, details)) return slot;
        }
        return -1;
    }

    private boolean pe$holdsPattern(int slot, ICraftingPatternDetails details) {
        final ItemStack there = pe$slot(slot);
        if (there == null || !(there.getItem() instanceof ICraftingPatternItem)) return false;
        final ItemStack declared = details.getPattern();
        if (declared == null || declared.getItem() == null) return false;
        return there.getItem() == declared.getItem() && there.getItemDamage() == declared.getItemDamage()
            && ItemStack.areItemStackTagsEqual(there, declared);
    }

    // ---------------------------------------------------------------- why a pattern was not announced

    /** The last "this pattern was not announced, because..." line, or {@code null}. Read by the status row. */
    public final String pe$lastSkip() {
        return pe$skipText;
    }

    private void pe$noteSkip(int slot, String why) {
        if (slot == pe$skipSlot && why != null && why.equals(pe$skipText)) return;
        pe$skipSlot = slot;
        pe$skipText = "slot " + slot + ": " + why;
    }

    // ---------------------------------------------------------------- one craft

    /**
     * <b>Whether a pushed pattern can be settled at all</b> - the read-only half of {@link #pe$craft}, used by
     * {@link #provideCrafting}. Everything it reads is either the altar's own structure or the recipe table; the essentia
     * in the network and the room in the ME output are deliberately not part of the answer, because they change every
     * second and are the push's business.
     */
    public final String pe$unservable(ICraftingPatternDetails details) {
        final String structure = pe$structureProblem();
        if (structure != null) return structure;
        if (details == null) return "pattern unreadable";
        final List<ItemStack> declared = pe$declared(details);
        if (declared.isEmpty()) return PeInfusionMatrixCore.PE_NO_RECIPE;
        final ItemStack center = declared.get(0);
        final List<ItemStack> offerings = declared.subList(1, declared.size());
        return pe$refusal(center, offerings, pe$itemsOf(offerings));
    }

    /**
     * <b>The first candidate row of {@code center} this altar can settle, or {@code null}.</b> A row qualifies when its
     * components match the offerings exactly ({@link PeThaumcraftRecipes.InfusionRow#componentsMatch(java.util.List)}),
     * the pedestal counter covers the offering count and the stability covers its instability. The first refusal met on
     * the way is returned through {@link #pe$refusal} so the status row can say which of the three failed.
     */
    private PeThaumcraftRecipes.InfusionRow pe$find(ItemStack center, List<ItemStack> offerings, int offeringCount) {
        final List<PeThaumcraftRecipes.InfusionRow> rows = PeThaumcraftRecipes.pe$infusionFor(center);
        if (rows.isEmpty()) {
            pe$lastRefusal = PeInfusionMatrixCore.PE_NO_RECIPE;
            return null;
        }
        String refusal = null;
        for (int i = 0; i < rows.size(); i++) {
            final PeThaumcraftRecipes.InfusionRow row = rows.get(i);
            if (row == null || !row.componentsMatch(offerings)) continue;
            final String pedestals = PeInfusionMatrixCore.pe$pedestalShortfall(pe$pedestals, offeringCount);
            if (pedestals != null) {
                if (refusal == null) refusal = pedestals;
                continue;
            }
            final String instability = PeInfusionMatrixCore.pe$instabilityShortfall(pe$stabilityTenths(),
                row.instability);
            if (instability != null) {
                if (refusal == null) refusal = instability;
                continue;
            }
            pe$lastRefusal = null;
            return row;
        }
        pe$lastRefusal = refusal == null ? PeInfusionMatrixCore.PE_NO_RECIPE : refusal;
        return null;
    }

    /** The refusal {@link #pe$find} would meet for this offer, or {@code null} when a row qualifies. */
    private String pe$refusal(ItemStack center, List<ItemStack> offerings, int offeringCount) {
        return pe$find(center, offerings, offeringCount) == null ? pe$lastRefusal : null;
    }

    /**
     * <b>The body of one push.</b> The order is the rule of this wave and every step says why it sits where it does:
     * <ol>
     * <li>the structure - a missing matrix, stone or brick refuses before anything is read;</li>
     * <li>the table - slot {@code 0} is the centre, the rest are the offerings, and the first candidate row that fits all
     * three gates wins ({@link #pe$find});</li>
     * <li>the product - both shapes of {@link PeThaumcraftRecipes.InfusionRow} (a replacement stack, or the centre with
     * its NBT patched), passed once through {@code pe$spectralAmount} (rows 27/28 only ever amplify the product);</li>
     * <li>the essentia - <b>every aspect simulated first</b>, and one short aspect refuses the whole craft: no product
     * written, no material spent, no essentia drawn;</li>
     * <li>the output - asked for (simulate) and then committed, both on their own copies because the commit zeroes the
     * stack it takes;</li>
     * <li>the bill - the essentia is drawn for real now, retried once per aspect for any shortfall and only ever
     * <em>diagnosed</em> beyond that, because the product has already landed and nothing may answer {@code false} after
     * the commit;</li>
     * <li>the material - the centre takes one item and every offering one apiece, again diagnosis only after the commit.</li>
     * </ol>
     * The one path that can still answer {@code false} after the commit is a store refusal itself, which returns before
     * the essentia is drawn - so "essentia spent, no product" cannot happen, and neither can "product landed, material
     * kept": the consumption is the last step of a committed craft.
     */
    private boolean pe$craft(ICraftingPatternDetails details, InventoryCrafting table) {
        final String structure = pe$structureProblem();
        if (structure != null) {
            pe$note(structure, false);
            return false;
        }
        final ItemStack center = table.getSizeInventory() > 0 ? table.getStackInSlot(0) : null;
        final List<ItemStack> offerings = pe$offerings(table);
        final int offeringCount = pe$itemsOf(offerings);
        final PeThaumcraftRecipes.InfusionRow row = pe$find(center, offerings, offeringCount);
        if (row == null) {
            pe$note(pe$lastRefusal, false);
            return false;
        }
        final ItemStack product = pe$product(row, center);
        if (product == null || product.stackSize <= 0) {
            pe$note(PeInfusionMatrixCore.PE_NO_RECIPE, false);
            return false;
        }
        product.stackSize = pe$host.pe$spectralAmount(product, product.stackSize);
        final Object grid = pe$host.pe$essentiaGrid();
        if (grid == null) {
            pe$note(PeInfusionMatrixCore.PE_NO_ESSENTIA_NETWORK, false);
            return false;
        }
        final Object machine = pe$host.pe$essentiaMachine();
        final String shortfall = pe$essentiaShortfall(grid, machine, row.aspects);
        if (shortfall != null) {
            pe$note(shortfall, false);
            return false;
        }
        if (!pe$host.storePartial(pe$copy(product), true)) {
            pe$note("no output space", false);
            return false;
        }
        if (!pe$host.storePartial(pe$copy(product), false)) {
            pe$note("no output space", false);
            return false;
        }
        pe$draw(grid, machine, row.aspects);
        pe$consume(table);
        pe$note(null, true);
        return true;
    }

    /**
     * <b>The product of one row</b>, in both shapes the recipe table carries: a replacement stack copied out of
     * {@link PeThaumcraftRecipes.InfusionRow#product}, or - for a row that patches the centre - a copy of the centre with
     * {@code row.label} written into its NBT, the value being that same stack's own serialisation.
     */
    private static ItemStack pe$product(PeThaumcraftRecipes.InfusionRow row, ItemStack center) {
        if (row == null || row.product == null) return null;
        if (!row.nbtPatch) return row.product.copy();
        if (center == null || center.getItem() == null) return null;
        if (row.label == null || row.label.isEmpty()) return null;
        final ItemStack patched = center.copy();
        patched.stackSize = 1;
        final NBTTagCompound value = new NBTTagCompound();
        row.product.writeToNBT(value);
        NBTTagCompound root = patched.getTagCompound();
        if (root == null) {
            root = new NBTTagCompound();
            patched.setTagCompound(root);
        }
        root.setTag(row.label, value);
        return patched;
    }

    /** Every aspect of the row simulated: {@code null} when the network can pay all of them, else the first short one. */
    private static String pe$essentiaShortfall(Object grid, Object machine, Map<String, Integer> aspects) {
        if (aspects == null || aspects.isEmpty()) return null;
        for (Map.Entry<String, Integer> entry : aspects.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            final int need = entry.getValue().intValue();
            if (need <= 0) continue;
            final long can = PeEssentiaNetwork.pe$extract(grid, entry.getKey(), need, machine, true);
            if (can < need) return "essentia " + entry.getKey() + " " + can + " < " + need;
        }
        return null;
    }

    /** Draws what {@link #pe$essentiaShortfall} approved, one aspect at a time, with the one allowed retry. */
    private static void pe$draw(Object grid, Object machine, Map<String, Integer> aspects) {
        if (aspects == null || aspects.isEmpty()) return;
        for (Map.Entry<String, Integer> entry : aspects.entrySet()) {
            if (entry == null || entry.getKey() == null || entry.getValue() == null) continue;
            final int need = entry.getValue().intValue();
            if (need <= 0) continue;
            long got = PeEssentiaNetwork.pe$extract(grid, entry.getKey(), need, machine, false);
            if (got < need) {
                // 模拟已经放行,实抽却少了:补抽一次(本波允许的唯一一次重试),之后只记诊断。
                got += PeEssentiaNetwork.pe$extract(grid, entry.getKey(), need - got, machine, false);
            }
            if (got < need) {
                PEDiagnostics.note("pe.thaumcraft.infusion.essentia", new IllegalStateException(
                    "committed output but drew " + got + "/" + need + " " + entry.getKey()));
            }
        }
    }

    /**
     * Takes the material of a committed craft: one centre item and one item per offering, walked slot by slot. A slot of
     * {@code 3} is three offerings ({@code componentsMatch} counts items, not stacks), so the whole slot goes. Nothing
     * here can refuse and nothing here is allowed to answer anything but "done" - the product has landed already.
     */
    private static void pe$consume(InventoryCrafting table) {
        if (table == null) return;
        try {
            final int size = table.getSizeInventory();
            for (int slot = 0; slot < size; slot++) {
                final ItemStack there = table.getStackInSlot(slot);
                if (there == null || there.stackSize <= 0) continue;
                // 槽 0 是中心物,只取 1 件;其余每一件祭品各取 1 件,一整格就是这些件数之和。
                table.decrStackSize(slot, slot == 0 ? 1 : there.stackSize);
            }
            table.markDirty();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.thaumcraft.infusion.consume", t);
        }
    }

    /** The offered stacks of a crafting table, from slot {@code 1} on, as copies; slot {@code 0} is the centre. */
    private static List<ItemStack> pe$offerings(InventoryCrafting table) {
        final List<ItemStack> offered = new ArrayList<ItemStack>();
        if (table == null) return offered;
        final int size = table.getSizeInventory();
        for (int slot = 1; slot < size; slot++) {
            final ItemStack stack = table.getStackInSlot(slot);
            if (stack != null && stack.stackSize > 0) offered.add(stack.copy());
        }
        return offered;
    }

    /** How many items a list of stacks holds: one per unit of {@code stackSize}, which is what {@code pe$plan} counts. */
    private static int pe$itemsOf(List<ItemStack> stacks) {
        int items = 0;
        if (stacks == null) return 0;
        for (int i = 0; i < stacks.size(); i++) {
            final ItemStack stack = stacks.get(i);
            if (stack != null && stack.stackSize > 0) items += stack.stackSize;
        }
        return items;
    }

    /** The items a pattern declares, in its own index order and without the empty cells - the centre first. */
    private static List<ItemStack> pe$declared(ICraftingPatternDetails details) {
        final List<ItemStack> declared = new ArrayList<ItemStack>();
        if (details == null) return declared;
        final IAEItemStack[] inputs = details.getInputs();
        if (inputs == null) return declared;
        for (int i = 0; i < inputs.length; i++) {
            final IAEItemStack input = inputs[i];
            if (input == null || input.getStackSize() <= 0L) continue;
            final ItemStack stack = input.getItemStack();
            if (stack == null || stack.stackSize <= 0) continue;
            declared.add(stack.copy());
        }
        return declared;
    }

    private static ItemStack pe$copy(ItemStack stack) {
        return stack == null ? null : stack.copy();
    }

    // ---------------------------------------------------------------- the status line

    /** Records why the altar refused; the block mirrors this string to its client once a second. */
    private void pe$note(String why, boolean settled) {
        final String text = why == null ? "" : why;
        pe$status = settled || text.length() <= PE_STATUS_MAX ? text : text.substring(0, PE_STATUS_MAX - 1) + "…";
        if (settled) pe$clear();
    }

    /** Forgets everything recorded about why something did not happen; a settled craft and a loaded counter both do. */
    private void pe$clear() {
        pe$status = "";
        pe$skipSlot = -1;
        pe$skipText = null;
    }

    /** The recorded refusal, or {@code null} when the last push settled. */
    public final String pe$refusal() {
        return pe$status;
    }

    /**
     * <b>The line the panel prints</b>: the missing structure piece, else the last refusal, else the altar's own numbers.
     * Empty while the row is switched off, so a block that does not carry it prints nothing.
     */
    public final String pe$statusText() {
        if (!functional()) return "";
        final String structure = pe$structureProblem();
        if (structure != null) return pe$withCounters(structure);
        if (pe$status != null && !pe$status.isEmpty()) return pe$withCounters(pe$status);
        final String skip = pe$skipText;
        if (skip != null) return pe$withCounters(skip);
        return pe$withCounters("ready pedestals " + pe$pedestals + " stability " + pe$stabilityText());
    }

    /**
     * <b>这行字尾上的两个计数</b> - {@code ped N/49} 与 {@code stab M/1024}，顺序固定，原因在前、计数在后。
     * 它们必须走这行字：面板挂在 {@code PEGTHatchClient} 上，够不着容器那条 bar 通道，而它手上那份端口副本是空壳
     * （槽里的物品不过线，计数器恒为 0，拿它画就等于永远显示"没吸"）。宿主每二十 tick 把这行字镜像给客户端，
     * 所以计数跟着这行字一起过线就够，不用另开一条通道。
     */
    private String pe$withCounters(String line) {
        return line + PE_COUNTER_JOIN
            + "ped "
            + pe$pedestals
            + "/"
            + PeInfusionMatrixCore.PEDESTALS_MAX
            + PE_COUNTER_JOIN
            + "stab "
            + pe$stabilisers
            + "/"
            + PeInfusionMatrixCore.STABILISERS_MAX;
    }

    // ---------------------------------------------------------------- NBT

    /** Writes both counters and the status line; the slots travel through the block's own slot codec. */
    public final void pe$writeToNBT(NBTTagCompound tag) {
        if (tag == null) return;
        tag.setInteger(NBT_PEDESTALS, pe$pedestals);
        tag.setInteger(NBT_STABILISERS, pe$stabilisers);
        tag.setString(NBT_STATUS, pe$status == null ? "" : pe$status);
    }

    /** Reads them back, clamped by the same two numbers the writers use - a hand-edited save cannot exceed the caps. */
    public final void pe$readFromNBT(NBTTagCompound tag) {
        if (tag == null) return;
        pe$pedestals = PeInfusionMatrixCore.pe$clampPedestals(tag.getInteger(NBT_PEDESTALS));
        pe$stabilisers = PeInfusionMatrixCore.pe$clampStabilisers(tag.getInteger(NBT_STABILISERS));
        pe$status = tag.hasKey(NBT_STATUS) ? tag.getString(NBT_STATUS) : "";
    }

    // ---------------------------------------------------------------- HatchPort

    @Override
    public HatchRole role() {
        return HatchRole.INFUSION_MATRIX_CELESTIAL;
    }

    /**
     * A port whose role is switched off keeps its place in the block's port map and does nothing (see {@link HatchPort}).
     * Thaumcraft itself is part of the answer: with the mod absent there is no matrix to load and no recipe to serve.
     */
    @Override
    public boolean functional() {
        return PeThaumcraftLink.pe$present() && pe$host != null
            && pe$host.pe$roleEnabled(HatchRole.INFUSION_MATRIX_CELESTIAL);
    }

    /** The host is the block; a port is never placed as a block, so this only has to be side effect free. */
    @Override
    public MetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTEHatchInfusionMatrixPort(pe$host, mTier, mDescriptionArray);
    }

    /** The world of the block this port belongs to, or {@code null} while it is not in one. */
    private World pe$world() {
        final IGregTechTileEntity base = pe$host == null ? null : pe$host.getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }
}
