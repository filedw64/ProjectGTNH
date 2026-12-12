package moze_intel.projecte.integration.ae2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.google.common.io.BaseEncoding;
import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.SecurityPermissions;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPartHost;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingGrid;
import appeng.api.networking.crafting.ICraftingJob;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.IInterfaceViewable;
import appeng.container.implementations.ContainerOptimizePatterns;
import appeng.core.features.registries.InterfaceTerminalRegistry;
import appeng.helpers.ICustomNameObject;
import appeng.me.cache.CraftingGridCache;
import appeng.parts.misc.PartInterface;
import appeng.tile.misc.TileInterface;
import appeng.tile.misc.TilePatternOptimizationMatrix;
import appeng.util.PatternMultiplierHelper;
import appeng.util.Platform;
import appeng.util.item.AEItemStack;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerChangedDimensionEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent.PlayerLoggedOutEvent;
import cpw.mods.fml.common.network.ByteBufUtils;
import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCraftResult;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.inventory.SlotCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.network.PacketBuffer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidContainerRegistry;
import net.minecraftforge.fluids.FluidStack;
import moze_intel.projecte.PECore;
import moze_intel.projecte.utils.ItemQuery;
import moze_intel.projecte.utils.ModNames;
import moze_intel.projecte.utils.NeCharBridge;
import moze_intel.projecte.utils.PeTargetNav;

public final class TerminalContainer extends Container {
    public static final int ITEM_PAGE_SIZE = 54, FLUID_PAGE_SIZE = 45;
    public static final int ACTION_FLUID_INVENTORY = 44, ACTION_DEPOSIT_ONE = 45;
    public static final int ACTION_MARK_GHOST = 46;
    /**
     * W59: the cache area. Its page steps one of {@link #CACHE_PAGES} (47), and its neighbour writes one of the five
     * management switches (48), whose key travels as the action text and whose value as the index. 47 and 48 are the
     * next free ids after {@link #ACTION_MARK_GHOST}.
     */
    public static final int ACTION_CACHE_PAGE = 47, ACTION_MANAGEMENT_SETTING = 48;
    /**
     * A2, the delivery loop. 49 delivers the pattern of one slot (the index is the container slot it comes from - the
     * encoder output or a cache cell - and the target is the interface the browser shows); 50 stores the entry
     * "the index-th interface of the browser answers to this search key" (the key is the action text) and 51 removes
     * that key again. They are the next free ids after {@link #ACTION_MANAGEMENT_SETTING}, and 50/51 are the whole
     * server side of the upload map - the editor that will call them is P2-B.
     */
    public static final int ACTION_UPLOAD_PATTERN = 49, ACTION_MAP_PUT = 50, ACTION_MAP_REMOVE = 51;
    /**
     * P2-B1, the three in-row buttons of the interface browser. 52 delivers the pattern of one container slot (the
     * slot number travels as the action text) into the interface the index names; 53 opens the GUI of the interface
     * the index names; 54 writes the stack on the player's cursor into the first free pattern slot of the interface
     * the index names. All three name their target explicitly instead of reading the selection, so a click cannot land
     * on a neighbour that the selection moved to between the packet and the tick that executes it. They are the next
     * free ids after {@link #ACTION_MAP_REMOVE}, and each one carries at most what its own click knows.
     */
    public static final int ACTION_INTERFACE_UPLOAD = 52, ACTION_INTERFACE_OPEN = 53, ACTION_INTERFACE_INSERT = 54;
    /**
     * P2-B2, the mapping board. 55 mirrors the text of the board's own key field into the server side field
     * {@link #mapKey}, exactly the way action 0 mirrors the storage search field into {@link #search}: the field is the
     * one place Player GTNH types a key, and the server needs the same text to resolve a delivery by it. No other id is
     * added - adding, removing, reloading and clearing the board are the two existing ids 50/51 plus two client-only
     * gestures, and none of them may carry a key of its own or the stored key and the used key would part ways again.
     */
    public static final int ACTION_MAP_KEY = 55;
    /**
     * P2-CD batch tools and encoding options. 56 rotates the output column of the processing editor by one step - the
     * ⇄ plate and the {@link #SW_CYCLE} switch are two entry points of that one action, not two implementations; 57
     * divides every amount of the editor by their shared GCD ("=1"); 58 writes one of the two attribute flags the
     * encoded pattern carries (index 0 substitute, 1 beSubstitute) as the action text, "1" on and "0" off.
     *
     * <p>None of the three is client only: each one rewrites editor state that lives on the server (the ghost cells,
     * or the flags {@link #encode} stamps into the pattern), so each one has to travel. They are the next free ids
     * after {@link #ACTION_MAP_KEY}, and no id below 56 changed meaning.</p>
     */
    public static final int ACTION_OUTPUT_ROTATE = 56, ACTION_REDUCE_RATIO = 57, ACTION_ENCODER_ATTR = 58;
    /**
     * P2-E NEI gestures. 59 is the Shift+wheel cycle of one ghost cell: the index is the absolute slot and the text is
     * the direction ("+" forward, "-" back). 60 is the Ctrl+Shift click of a NEI recipe page: it pulls the ingredients of
     * the 3x3 grid out of the network and registers the cells the network cannot fill. Both rewrite editor state the
     * server owns, so both travel - answering either on the client would leave the two sides describing a different
     * cell. They are the next free ids after 58, and no id at or below 58 changed meaning.
     */
    public static final int ACTION_CYCLE_GHOST = 59, ACTION_PULL_RECIPE = 60;
    /**
     * P2-F: the one entry of the craft panel. 61 toggles the status view - the same panel, showing the crafting jobs
     * of this network while no order is pending. It travels instead of staying a client flag because the mode, the CPU
     * list and every number on that face are server state ({@link #PANEL_STATUS}, {@link #statusTag}); 61 is the first
     * free id after {@link #ACTION_PULL_RECIPE} and no id at or below 60 changed meaning. No second panel and no
     * second entry point exists: this id opens the panel {@link #ACTION_CRAFT_CANCEL} closes.
     */
    public static final int ACTION_CRAFT_STATUS = 61;
    /**
     * AE2FC's "sort now" half of the fluid-prioritize switch ({@code PatternTerminal.Prioritize} value 2). The switch
     * itself is the ordinary management setting {@code 48} carrying {@link #SW_PRIORITIZE}; this action is the click that
     * applies the order it selects, which is why the two are separate packets in the reference mod as well.
     */
    public static final int ACTION_ENCODER_PRIORITIZE = 63;
    /**
     * AE2's right-click half of the fake slot table, carried as one action because the server owns the cursor stack and
     * the decision depends on it: {@code AEBaseContainer.doAction:688-708} answers a right click with
     * {@code SPLIT_OR_PLACE_SINGLE}, whose four branches all hang on what the player holds.
     */
    public static final int ACTION_GHOST_RIGHT = 64;
    /**
     * The three per-cell states of the encoder column, painted as a low alpha wash under the cell and shipped in the
     * snapshot as {@code ghostState}: <b>missing</b> (the network neither stores it nor can craft it), <b>stored</b> (it
     * is in the network right now) and <b>craftable</b> (not in stock, but a pattern can produce it). The fourth value
     * is "this cell is empty" and is what an untouched entry of the array holds, so a cell with nothing in it is never
     * wrapped in a colour.
     */
    public static final byte GHOST_MISSING = 0, GHOST_STORED = 1, GHOST_CRAFTABLE = 2, GHOST_EMPTY = 3;
    /** Undo of the encoder column (Ctrl+Z): pops the last editor state pushed before a destructive edit. */
    public static final int ACTION_ENCODER_UNDO = 65;
    /**
     * Ctrl+left click on an encoder cell: an input cell moves into the not-consumed row and an NC cell moves back, so
     * marking one ingredient as a catalyst no longer means dragging it across the window into one of nine slots.
     */
    public static final int ACTION_GHOST_NC_TOGGLE = 66;
    /** Ctrl+left click on the storage grid: pin or unpin that item for this player (across terminals and relogs). */
    public static final int ACTION_TOGGLE_PIN = 67;
    /** Ctrl+C / Ctrl+V on the encoder column: the whole editor as one shareable payload (player NBT, survives relog). */
    public static final int ACTION_ENCODER_COPY = 68, ACTION_ENCODER_PASTE = 69;
    /** Ctrl+middle click on a cache cell: rename the encoded pattern in it (index = persistent slot, text = new name). */
    public static final int ACTION_RENAME_PATTERN = 70;
    /** Essentia view: one click on an aspect row moves essentia between the network and the container in the cursor. */
    public static final int ACTION_ESSENTIA_TRANSFER = 71;
    /**
     * Left click with an empty hand on a fluid row: take the fluid out as its drop item. Only possible while AE2FC's
     * fluid discretizer is on the grid - it is the handler that mirrors fluids into the item channel.
     */
    public static final int ACTION_FLUID_DROP = 72;
    /**
     * FIXINJECT: 62 is the Shift+left click on one of the player's own inventory slots - the stack sitting there is
     * handed to the network and whatever the network does not take goes back into that same slot. The gesture needs an
     * id of its own because the amount a network accepts depends on what it already holds: neither side can compute
     * that remainder, and a guess would not merely be wrong once but stay wrong, because a click whose two answers
     * differ mutes the very slot sync that would repair it (NetHandlerPlayServer:677-680). The click therefore answers
     * the same {@code null} on both sides (:transferStackInSlot) and only the server books the move. 62 is the first
     * free id after {@link #ACTION_CRAFT_STATUS} and no id at or below 61 changed meaning.
     */
    public static final int ACTION_SHIFT_INJECT = 62;
    /** Substitution attributes an encoded pattern carries, in the order {@link #ACTION_ENCODER_ATTR} indexes them. */
    public static final int ATTR_SUBSTITUTE = 0, ATTR_BE_SUBSTITUTE = 1;
    /** Display modes of the management list: everything, the visible providers, or only the ones with a free slot. */
    public static final int DISPLAY_ALL = 0, DISPLAY_VISIBLE = 1, DISPLAY_NOT_FULL = 2;
    /** What the pattern search matches: the outputs only, the inputs only, or both (its default). */
    public static final int SEARCH_OUTPUT = 0, SEARCH_INPUT = 1, SEARCH_BOTH = 2;
    public static final int PATTERN_BLANK = 9, PATTERN_OUTPUT = 10;
    public static final int INPUT_START = 11, INPUT_SIZE = 256;
    public static final int OUTPUT_START = 267, OUTPUT_SIZE = 128;
    /**
     * W58: the NC (not consumed) region, one row appended after the two ghost regions so that no existing slot number
     * moves - the twelve thousand saves that already carry a Tianquan inventory keep reading the same indices. Its
     * cells are ordinary ghosts holding one item each; the region, not the cell, is what says "not consumed": the
     * encoder writes every occupied cell here as a Count 0 entry (:patternTag), and the plain encode button never reads
     * the region at all (:encode).
     */
    public static final int NC_START = 395, NC_SIZE = 9;
    /**
     * W59: the pattern cache area - 36 real slots (4x9) an encoded pattern lands in before it is delivered anywhere.
     * The window shows two of those four rows at a time (see {@link #layoutCacheSlots}), and both the page and its
     * count are server owned exactly like the interface page of W48: two sides that disagree on the page are a click
     * that opens the wrong slot. Appended after the NC region, so no existing slot number moves.
     */
    public static final int CACHE_START = NC_START + NC_SIZE, CACHE_SIZE = 36;
    public static final int CACHE_COLUMNS = 9, CACHE_ROWS_SHOWN = 2;
    public static final int CACHE_PAGE_SIZE = CACHE_COLUMNS * CACHE_ROWS_SHOWN;
    public static final int CACHE_PAGES = CACHE_SIZE / CACHE_PAGE_SIZE;
    /**
     * One past the last editor slot (the ghost regions and the NC row). The editors end here and the cache area starts
     * here, which is what keeps a ghost write (action {@link #ACTION_MARK_GHOST}) out of a real cache slot.
     */
    public static final int EDITOR_END = CACHE_START;
    /** 9 crafting mirrors + blank pattern + encoded pattern + 256 inputs + 128 outputs + 9 NC + 36 cache slots. */
    public static final int INVENTORY_SIZE = CACHE_START + CACHE_SIZE;
    /**
     * Screen geometry of the cache area, gui relative, in the free band under the storage column. Two rows of nine at
     * 18 pixels fit the 164 pixel panel (6..166); a slot outside the visible page is parked far outside the window,
     * which is how a container whose slots are all real shows one page of them (GuiContainer's hit test is a plain
     * rectangle check on these two fields, so a parked slot cannot be hovered).
     */
    public static final int CACHE_X = 6, CACHE_Y = 380, CACHE_PARKED_X = -1000, CACHE_PARKED_Y = -1000;
    public static final int GHOST_COLUMNS = 16, INPUT_ROWS = 4, OUTPUT_ROWS = 2;
    public static final int INPUT_PAGE_SIZE = GHOST_COLUMNS * INPUT_ROWS;
    public static final int OUTPUT_PAGE_SIZE = GHOST_COLUMNS * OUTPUT_ROWS;
    public static final int PAGE_COUNT = INPUT_SIZE / INPUT_PAGE_SIZE;
    /**
     * Output pages are half as large as input pages (2 rows against 4), so the two regions only happen to have the same
     * page count: {@code OUTPUT_SIZE / OUTPUT_PAGE_SIZE} = 4 while {@code PAGE_COUNT} = 4 as well, but the equality is
     * a coincidence of the current sizes and was still what the output pager used. Any later change to either size
     * would have silently mis-paged the output region, so the second count exists from here on and each pager reads its
     * own.
     */
    public static final int OUTPUT_PAGE_COUNT = OUTPUT_SIZE / OUTPUT_PAGE_SIZE;
    /**
     * Rows one page of the merged storage area holds. The old item grid (54) and fluid grid (45) were replaced by a
     * single viewport of nine by twelve cells, so a page is 108 rows of any mix of the two kinds - there is no longer a
     * second grid to split the page between.
     */
    public static final int STORAGE_PAGE_SIZE = 108;
    /** NEI one-click recipe transfer (client to server): 3x3 crafting grid, extended inputs, extended outputs. */
    public static final int ACTION_FILL_CRAFTING = 19, ACTION_FILL_INPUTS = 20, ACTION_FILL_OUTPUTS = 21;
    /**
     * W58: the two NC actions - the encode button of the NC region (42, no index, no text) and one cell of it being
     * set or emptied from the cursor (43, index = cell 0..NC_SIZE-1). 42 and 43 are the next free ids after
     * {@link #ACTION_INTERFACE_SEARCH} (41).
     */
    public static final int ACTION_ENCODE_NC = 42, ACTION_SET_NC_GHOST = 43;
    /** Interface browser: one selected interface, 9x3 patterns per page. */
    public static final int INTERFACE_COLUMNS = 9, INTERFACE_ROWS = 3;
    public static final int INTERFACE_PAGE_SIZE = INTERFACE_COLUMNS * INTERFACE_ROWS;
    /** Blank pattern refill, interface selection and the right-click half-stack take. */
    public static final int ACTION_REFILL_BLANKS = 22, ACTION_SELECT_INTERFACE = 23, ACTION_EXTRACT_HALF = 24;
    /** Shift + left click in the storage grid: the same stack the plain left click takes, straight into the backpack. */
    public static final int ACTION_TAKE_STACK = 30;
    /**
     * Craft flow: the amount panel posts action 13, or 28/29 while Shift or Ctrl is held, which is the auto start AE2
     * hangs on exactly those two keys (PacketCraftRequest.java:116-117 -> ContainerCraftConfirm:143-157). The confirm
     * panel then cancels (25), submits the picked CPU index (26), or asks for the "no pattern produces this" hint (27).
     */
    public static final int ACTION_CRAFT_CANCEL = 25, ACTION_CRAFT_CONFIRM = 26, ACTION_CRAFT_IMPOSSIBLE = 27;
    public static final int ACTION_CRAFT_AUTO = 28, ACTION_CRAFT_FOLLOW = 29;
    /**
     * P2-F: which of the two faces the one craft panel shows, shipped as the snapshot key {@code panelMode}. The
     * server decides it in {@link #refresh()} and the client only reads it: "is there an order to answer" is
     * {@link #pendingConfirm}, and a client that derived the mode would answer that question from a snapshot one beat
     * behind - showing a confirm screen for an order that has just settled. An order always wins over the status view.
     */
    public static final int PANEL_NONE = 0, PANEL_CONFIRM = 1, PANEL_STATUS = 2;
    /**
     * The three buttons of W31: the pattern optimizer on the confirm panel (31) and the two encoder tools, clear (32)
     * and the ghost factor carried in the action text as "*n"/"/n" (33).
     */
    public static final int ACTION_OPTIMIZE_PATTERNS = 31, ACTION_ENCODER_CLEAR = 32, ACTION_ENCODER_SCALE = 33;
    /**
     * Plan blocks of the confirm panel: 4 columns of 4 rows per block and page, 16 entries each. Only the visible page
     * ever travels: a late game order holds thousands of plan entries, and the whole snapshot is one NBT compound whose
     * length header is a java short (PacketBuffer:95 writes it, :105 reads it back), so 32767 compressed bytes is the
     * ceiling of the packet. {@link #PLAN_CAP} bounds what one block keeps in memory, {@link #MISSING_CAP} what the
     * bookmark button can carry.
     */
    public static final int PLAN_COLUMNS = 4, PLAN_ROWS = 4, PLAN_PAGE_SIZE = PLAN_COLUMNS * PLAN_ROWS;
    /** Paging of the two plan blocks: the action text names the block ("c" craft, "s" stored), the index the step. */
    public static final int ACTION_PLAN_PAGE = 34;
    /**
     * W43 buttons. Renaming (35) carries the new label as the action text and the ordinal of the interface in the
     * browser as the index; multiplying (36) a signed bit count ("+3"/"-1") plus the same ordinal. Both write into an
     * interface of the network, so both need BUILD. The three view preferences (37/38/39) carry their value as text
     * and are display choices only: range checked, never permission checked.
     */
    public static final int ACTION_RENAME_INTERFACE = 35, ACTION_MULTIPLY_PATTERNS = 36;
    public static final int ACTION_SORT_BY = 37, ACTION_SORT_DIR = 38, ACTION_TYPE_FILTER = 39;
    /**
     * W46: Shift + locate of the interface browser (InterfacePanel) teleports the player next to the interface the
     * browser shows; the index is the same ordinal renaming (35) uses and the text stays empty. BUILD guarded.
     */
    public static final int ACTION_TELEPORT_INTERFACE = 40;
    /**
     * W48: the network wide interface search. Its text is eight NUL separated segments - mode, the three queries (name,
     * inputs, outputs), the three filters and the page number - and its index is the ordinal of the interface the click
     * selected, or -1 for "keep the selection". Selecting through this action is what lets the three existing interface
     * actions (rename 35, multiply 36, teleport 40) work unchanged in the new view: all of them resolve their index
     * against the same {@link #collectInterfaces} list this action writes into {@code interfaceIndex}.
     */
    public static final int ACTION_INTERFACE_SEARCH = 41;
    /** Rows of one result page: the eight lines of the list area (InterfacePanel.LIST_Y, one line every 6 pixels). */
    public static final int SEARCH_PAGE_SIZE = 4;
    /** Filters of the network search, one bit each in the action text; the third filter has no rule and is never set. */
    public static final int SEARCH_FILTER_EMPTY = 1, SEARCH_FILTER_BROKEN = 2;
    /** Length of one query; the storage query of action 0 is capped at the same number. */
    private static final int SEARCH_TEXT_MAX = 64;
    /** Separator of the action text segments and of the names of one pattern side (no keyboard types either one). */
    private static final char ACTION_SEPARATOR = (char) 0, NAME_SEPARATOR = (char) 1;
    /**
     * Caps of the pattern index, all three of them hard. {@link #INDEX_INTERFACE_CAP} bounds the map and therefore the
     * interfaces one sweep visits, {@link #INDEX_PATTERN_CAP} the patterns of one interface and
     * {@link #INDEX_NAME_CAP} the names of one pattern side (a work bench pattern has nine inputs and one output, so
     * that cap only cuts an unusual processing pattern). An interface past a cap is listed as "not indexed" instead of
     * being answered with a wrong zero.
     */
    private static final int INDEX_INTERFACE_CAP = 512, INDEX_PATTERN_CAP = 64, INDEX_NAME_CAP = 9;
    /** Work per server tick: pattern decodes, signature checks, and the idle re-sweep that picks up outside writes. */
    private static final int INDEX_PATTERNS_PER_TICK = 32, INDEX_CHECKS_PER_TICK = 32, INDEX_REFRESH_TICKS = 1200;
    /** Sort keys of the storage view: name, amount, mod. */
    public static final int SORT_NAME = 0, SORT_COUNT = 1, SORT_MOD = 2;
    /** Type filter of the storage view: both lists, items only, fluids only, craftable only, NBT only. */
    public static final int TYPE_ALL = 0, TYPE_ITEMS = 1, TYPE_FLUIDS = 2, TYPE_CRAFTABLE = 3, TYPE_NBT = 4;
    /**
     * The essentia view: the same fluid channel, cut down to Thaumic Energistics' aspect gasses. TE puts essentia on the
     * Forge fluid channel as {@code GaseousEssentia}, so this filter is the whole "third zone" - what it adds over the
     * fluid list is the unit (essentia instead of milli-buckets) and the container path (phials and jars are not Forge
     * fluid containers, so the ordinary fluid transfer cannot move them: {@link #transferEssentia}).
     */
    public static final int TYPE_ESSENTIA = 5;
    /**
     * Player wide storage of the three view preferences: these keys live in the {@link EntityPlayer#PERSISTED_NBT_TAG}
     * subtree ("PlayerPersisted") of the entity data, which MC saves as "ForgeData" (Entity:1517-1519, read back
     * :1606-1608) and copies onto the respawned player (EntityPlayer:2293-2299). They are keys of the player and not of
     * the terminal, so the block terminal, the part terminal and the portable terminal all open on the same three
     * values; the prefix keeps them inside this mod's own namespace.
     */
    public static final String PREF_SORT_BY = "pe_ae_sort_by", PREF_SORT_DIR = "pe_ae_sort_dir",
            PREF_TYPE_FILTER = "pe_ae_type_filter";
    /** Longest custom interface name that is kept; a row of the browser is far narrower than this. */
    private static final int NAME_MAX = 48;
    /** Largest bit shift one request may carry; the pattern's own budget is always the tighter bound. */
    private static final int BITS_MAX = 30;
    private static final int PLAN_CAP = 1024;
    /** Missing rows shipped for the bookmark button; the two counts beside them carry the real size. */
    private static final int MISSING_CAP = 8;
    /**
     * The seven switches, in the order the snapshot ships them: the NBT key each one lives under
     * ({@link TerminalHost#SETTINGS_KEY}), the largest value it may take, and the value it reads as while the host
     * carries none. The host is their only storage and this class keeps no field for any of them - the arrays below
     * name the keys, they are not a second copy of the values. The first five are W59's management switches; the last
     * two are P2-CD's encoding options (merge at the NEI transfer, cycle the output order) and default to off, so a
     * terminal that never touched them encodes exactly what it encoded before this round.
     */
    private static final String[] SETTING_KEYS = {TerminalHost.UPLOAD, TerminalHost.DISPLAY_MODE,
            TerminalHost.SHOW_SLOTS, TerminalHost.SEARCH_MODE, TerminalHost.EXPANDED,
            TerminalHost.MERGE_TRANSFER, TerminalHost.CYCLE_OUTPUT, TerminalHost.HOT_INGOT,
            // AE2FC alignment: the reference mod's fluid-prioritize and invert switches of the pattern terminal.
            TerminalHost.PRIORITIZE, TerminalHost.INVERTED,
            // 3x3 手摆格的语义开关（0 合成台 / 1 编码态），见 TerminalHost#CRAFT_MODE。
            TerminalHost.CRAFT_MODE};
    private static final int[] SETTING_MAX = {1, 2, 1, 2, 1, 1, 1, 1, 1, 1, 1};
    /**
     * P2-B2: the display default is {@link #DISPLAY_ALL} and not {@link #DISPLAY_NOT_FULL}. The switch had no button
     * before this round, so no saved terminal can carry a value of its own - but the moment one does have a button, a
     * default that filtered the browser would hide rows the player never asked to hide. The filter is therefore opt in,
     * and a fresh terminal lists exactly the interfaces it listed before this round.
     *
     * FIXPATTERN G1: the upload default is {@code 0} as well, one step further along the same rule. Nothing in this
     * table is serialised: a host answers its own stored value for every key some player has ever moved, and this table
     * only reaches the keys that were never written ({@link TerminalHost#setting}). So the value below can never overturn
     * a switch a terminal already carries, and the only terminals it decides are the ones that never asked. An upload
     * switch that is on by default takes the pattern out of slot 10 on the same click that encoded it - a stack leaving
     * the slot the player is looking at, without his request - so it opts in like the two encoding options after it. A
     * terminal that turns it on keeps the whole feature, and its staging line now names the cell it used (:autoUpload).
     */
    /**
     * 默认第 11 项 = {@code CRAFT_MODE} 的 1（编码态）。这是<b>安全的那一侧</b>：编码态的补全只写 ghost，
     * 永远不产生真物品，所以"没按过按钮"的存档也不会继承刷物品那条路；要当合成台用就按一下开关。
     */
    private static final int[] SETTING_DEFAULT = {0, DISPLAY_ALL, 1, SEARCH_BOTH, 0, 0, 0, 0, 0, 0, 1};
    /**
     * Ordinals into those two tables, so no call site repeats a string or a literal. P2-CD appended the two encoding
     * options at the end: {@link #SW_EXPANDED} and everything before it keeps the ordinal it had, so a terminal saved
     * by an earlier round reads back exactly the values it wrote.
     */
    public static final int SW_UPLOAD = 0, SW_DISPLAY = 1, SW_SLOTS = 2, SW_SEARCH = 3, SW_EXPANDED = 4,
            SW_MERGE = 5, SW_CYCLE = 6, SW_HOT_INGOT = 7, SW_PRIORITIZE = 8, SW_INVERTED = 9,
            /** 3x3 手摆格的语义开关：0 = 合成台，1 = 编码态（{@link TerminalHost#CRAFT_MODE}）。 */
            SW_CRAFT_MODE = 10;
    /**
     * Rows of the mapping board that travel in a snapshot. The map itself holds {@link PatternUploader#MAP_MAX}
     * entries and every one of them is still resolved by a delivery; this is only how many the board can draw, and it
     * is bounded because the snapshot budget is shared with the storage page, the plan cells and the alerts.
     */
    public static final int MAP_BOARD_MAX = 32;
    /** Snapshot key of one switch, for the panels that read the value the server shipped back. */
    public static String settingKey(int index) { return SETTING_KEYS[index]; }

    /** Largest value one switch may take, so a button can cycle it without repeating a literal. */
    public static int settingMax(int index) { return SETTING_MAX[index]; }
    /**
     * Byte budget of one snapshot, measured after compression: the compound's length is a java short
     * (PacketBuffer:95 writes it, :105-114 reads it back), so 32767 is the hard ceiling and this leaves the headroom.
     */
    private static final int SNAPSHOT_BUDGET = 28000;
    /**
     * Last resort of {@link #fitSnapshot}: one CPU row per CPU of the network is the only unbounded header left. P2-F
     * also uses it as the build time cap of the status rows ({@link #statusTag}), so the new face costs the same
     * bounded amount as the CPU table of the confirm face instead of reaching the budget on every snapshot.
     */
    private static final int CPU_BUDGET_ROWS = 24;
    /**
     * Alert strip of the confirm panel. Severities are ordered so the client can tint a row, and the queue is a ring:
     * the oldest notice is dropped once the player has {@link #NOTICE_MAX} of them.
     */
    private static final int NOTICE_INFO = 0, NOTICE_WARN = 1, NOTICE_ERROR = 2, NOTICE_MAX = 8;
    /** How long a notice survives a closed panel; 10 minutes covers "close, fix the network, reopen". */
    private static final long NOTICE_TTL = 600000L;
    /**
     * Ghost amounts are also mirrored into the stack tag: the pattern encoder writes an int "Count" that AE2 reads
     * back (appeng/util/Platform.java:1812-1818), but this inventory saves through ItemStack.writeToNBT whose
     * "Count" is a byte (MC ItemStack:178 writes, :195 reads), so the byte alone cannot survive a save/load.
     */
    public static final String GHOST_COUNT = "peGhostCount";
    /** ByteBufUtils.writeUTF8String keeps the action text below a two byte varint, so 16383 bytes is the ceiling. */
    private static final int MAX_PAYLOAD = 16000;

    public final EntityPlayer player;
    private final TerminalHost host;
    private final int portableSlot;
    private final IInventory persistent;
    public final InventoryCrafting crafting;
    private final InventoryCraftResult result = new InventoryCraftResult();
    public final List<IAEItemStack> itemView = new ArrayList<>();
    public final List<IAEFluidStack> fluidView = new ArrayList<>();
    /** Interfaces of this grid in stable order; the GUI shows one selected interface per page set. */
    public final List<InterfaceRef> interfaces = new ArrayList<>();
    /** Fold of the last view (see {@link #refresh}) and the row count it was taken at. */
    private long viewIdentity = Long.MIN_VALUE;
    private long chamberSignature;
    private int viewIdentityRows = -1;
    /** Rows the current page holds, recomputed by every refresh; only used to notice a page that got shorter. */
    private int viewRows;
    public int itemPage, fluidPage, interfaceIndex, interfacePage, inputPage, outputPage, version;
    /**
     * P2-CD: identity of the selection inside {@link #interfaces}, in the {@link InterfaceRef#key()} form. The ordinal
     * above is a position in a list the display switch rebuilds, so the two are kept together and written through
     * {@link #select}: a filter change that moves the rows cannot move the selection onto a neighbour.
     */
    private String selectionKey = "";
    public String search = "";
    /**
     * P2-B2: the text of the mapping board's own key field, mirrored by {@link #ACTION_MAP_KEY}. It is not a second
     * copy of anything: the upload map lives in the host NBT and {@link #uploadKey()} is the only reader of this field,
     * so "the key that was stored" and "the key that is resolved" are one string by construction.
     */
    public String mapKey = "";
    /** Storage view order of the grid ({@link #SORT_NAME}, {@link #SORT_COUNT}, {@link #SORT_MOD}). */
    public int sortBy;
    /** 1 ascending, -1 descending: the order of both lists of the storage view. */
    public int sortDir = 1;
    /** {@link #TYPE_ALL} or one of the four filters that cut the storage view before it is paged. */
    public int typeFilter;
    /** W48 view of the interface browser: 0 = the selector (one interface at a time), 1 = the network result list. */
    public int searchMode;
    /** The three queries of the network view: interface name, pattern inputs, pattern outputs; never null. */
    public final String[] searchQuery = {"", "", ""};
    /** {@link #SEARCH_FILTER_EMPTY} | {@link #SEARCH_FILTER_BROKEN}; the third filter of the action text has no rule. */
    public int searchFilter;
    /** Visible page of the result list, its page count and the numbers the header reports (all written by refresh). */
    public int searchPage, searchPages = 1, searchTotal, searchDone, searchCount;
    /**
     * W48 pattern summaries of this network, keyed by {@link InterfaceRef#key()}: the whole cache of the network view.
     * It is bounded by {@link #INDEX_INTERFACE_CAP} entries and holds no item stack and no inventory once an entry is
     * ready, so a closed terminal drops it with the container.
     */
    private final Map<String, Digest> digests = new HashMap<>();
    /** Interfaces of the running sweep, the cursor into it, and the summary that is being filled right now. */
    private final List<InterfaceRef> sweep = new ArrayList<>();
    private int sweepAt, sweepSize;
    private boolean sweepStale;
    private int sweepFinishedAt;
    private Digest building;
    /** Set whenever the queries, the filters or a summary changed: the filtered list is rebuilt once per change. */
    private boolean searchDirty = true;
    /** Fingerprint of the interface list of the last rebuild, so a refresh only re-filters when the list moved. */
    private int searchFingerprint;
    /** Filtered ordinals of the network view: {ordinal, matched patterns, state 0 ready / 1 indexing / 2 capped}. */
    private final List<int[]> searchHits = new ArrayList<>();
    private int ticks;
    /** Consecutive interruption checks that named a cause; the session ends on the second one ({@link #interrupted}). */
    private int failureStreak;
    private java.util.concurrent.Future<ICraftingJob> pendingCraft;
    private IGrid pendingGrid;
    /** The order the confirm panel is about; null while no panel is open and after every settle path. */
    private CraftConfirm pendingConfirm;
    /**
     * P2-F: true while the player asked for the status face of the panel ({@link #PANEL_STATUS}). It is the only state
     * the new face owns, it survives no longer than this container, and an order that takes the panel over clears it
     * ({@link #beginCraft}) - so "the panel is in status mode" can never outlive the order that replaced it.
     */
    private boolean statusView;
    /** Plan walk of that order, built once per job: populatePlan rebuilds the whole tree, not a per snapshot cost. */
    private PlanIndex plan;
    /** Visible page of the two plan blocks; the client asks for a step and the server clamps it to its own list. */
    private int craftPage, storedPage;
    /** Server ticks an unfinished order may wait before it is dropped; a finished job holds its whole plan in memory. */
    private static final int CRAFT_TIMEOUT = 1200;
    private boolean initialized;
    /** substitute/beSubstitute of the decoded pattern in slot 10; written back by {@link #encode(boolean)}. */
    private boolean substitute, beSubstitute;
    /** Values of the {@code encodeMode} snapshot field: which of the two encode buttons was used last. */
    public static final int MODE_CRAFTING = 0, MODE_PROCESSING = 1;
    /**
     * AE2/AE2FC alignment: the mode of the last encode, shipped back so the tool buttons of the column can step aside
     * when they have nothing to act on. It defaults to processing because that is the state a fresh terminal is in for
     * every tool this window already had (the rotate plate and the ratio tool were never hidden before this round), so
     * a terminal that has not encoded yet shows exactly the controls it showed before.
     */
    private int lastEncodeMode = MODE_PROCESSING;
    /** Content of slot 10 the editors were last decoded from, so one pattern is decoded exactly once. */
    private ItemStack decodedPattern;
    public NBTTagCompound clientSnapshot = new NBTTagCompound();
    /** W59: server owned page of the cache area; the client mirrors it from the snapshot, it is never its own opinion. */
    public int cachePage;
    /** The page and the folded flag the slots were last placed for, so a tick that changes neither moves nothing. */
    private int cacheLayout = -1;
    /** The 36 cache slots in inventory order; {@link #layoutCacheSlots} moves the visible page into the window. */
    private final Slot[] cacheSlots = new Slot[CACHE_SIZE];
    /**
     * P2-B2: the content each cache cell received from an ambiguity staging, or null for a cell that holds what the
     * player put there. The badge is this array read through the snapshot; {@link #sweepStaged()} is what ends it.
     */
    private final ItemStack[] staged = new ItemStack[CACHE_SIZE];
    /** Marked cells, so the per tick sweep is one comparison while nothing is staged (the steady state). */
    private int stagedCount;
    /**
     * P2-B2: the mapping board as the client shows it - one row per stored key of the upload map, already resolved
     * against the live interface list. Rebuilt only when {@link #boardSignature()} moves (an edit of the map, or an
     * interface appearing, vanishing or being renamed), never per frame.
     */
    private final List<MapRow> mapBoard = new ArrayList<>();
    private int boardSignature;
    /** Bumped by the only two writers of the upload map, so a stored entry cannot hide behind an unchanged size. */
    private int mapVersion;
    /** Set by the first cross dimension message: the event and the tick check must not both speak. */
    private boolean dimensionNoticed;
    /**
     * P2-E Shift+wheel: the alternatives of one cell, cached so a burst of wheel ticks costs one walk of the network.
     * The key is structural - the slot, the identity the list was built for ({@link GhostAlternatives#sameIdentity}:
     * item and damage, or the same fluid) and the tick it was built at. Stepping the amount or cycling the cell does
     * not change that identity, so both reuse the entry; a different stack in the same cell, or an entry older than
     * {@link #CANDIDATE_TTL_TICKS}, rebuilds it. Nothing here runs while the player is not turning the wheel.
     */
    private static final int CANDIDATE_TTL_TICKS = 20;
    /** Cells whose list is remembered; a gesture walks one cell at a time, so only a player ever reaches this cap. */
    private static final int CANDIDATE_CACHE_MAX = 8;
    private final Map<Integer, Alternatives> alternativeCache = new HashMap<>();
    /** Cell of the last cycle (-1 while none ran) and what the client needs to label it: index, real count, shipped list. */
    private int cycleSlot = -1, cycleIndex, cycleCount;
    private String cycleList = "";
    /** The manual 3x3 grid: the cells a Ctrl+Shift pull fills, and the bound of {@link #pendingFill}. */
    private static final int CRAFTING_GRID = 9;
    /**
     * P2-E Ctrl+Shift pull: the grid cells the network could not fill, so the next arrival tops them up without a second
     * click. The array itself is the bound - one entry per crafting cell, no static state - and an entry also dies at
     * {@link #MISSING_TTL_TICKS}, on the first rewrite of the grid ({@link #clearEncoder}, {@link #fillCrafting}), on a
     * new pull and in {@link #onContainerClosed}. The retry runs once per {@link #MISSING_RETRY_TICKS} ticks and asks
     * the network in SIMULATE mode first, so an empty network costs one query per second while something is waiting.
     */
    private static final int MISSING_TTL_TICKS = 2400;
    private static final int MISSING_RETRY_TICKS = 20;
    private final Pending[] pendingFill = new Pending[CRAFTING_GRID];
    private int pendingAt;

    /** One cached alternatives list and what it was built for. */
    private static final class Alternatives {
        final ItemStack base;
        final int built;
        final List<ItemStack> list;
        Alternatives(ItemStack base, int built, List<ItemStack> list) {
            this.base = base; this.built = built; this.list = list;
        }
    }

    /** One registered cell of the manual grid: which cell, what it waits for, and when it was registered. */
    private static final class Pending {
        final int slot;
        final IAEItemStack want;
        final int born;
        Pending(int slot, IAEItemStack want, int born) { this.slot = slot; this.want = want; this.born = born; }
    }

    public TerminalContainer(EntityPlayer player, TileSuperTerminal tile) {
        this(player, TerminalHost.of(tile));
    }

    public TerminalContainer(EntityPlayer player, ItemPortableTerminal item, ItemStack stack, int slot) {
        this(player, TerminalHost.portable(player, item, stack, slot));
    }

    public TerminalContainer(EntityPlayer player, TerminalHost host) {
        this.player = player;
        this.host = host;
        loadViewPrefs();
        loadPins();
        this.persistent = host.inventory();
        this.portableSlot = host.hostSlot();
        crafting = new InventoryCrafting(this, 3, 3);
        for (int i = 0; i < 9; i++) crafting.setInventorySlotContents(i, copy(persistent.getStackInSlot(i)));
        for (int i = 0; i < 9; i++) addSlotToContainer(new Slot(crafting, i, 230 + i % 3 * 18, 28 + i / 3 * 18));
        addSlotToContainer(new SlotCrafting(player, crafting, result, 0, 294, 46));
        // Blank patterns and encoded outputs are shared by both encoders.
        addSlotToContainer(new Slot(persistent, PATTERN_BLANK, 230, 110));
        // Slot 10 is both the encoder output and the decoder input: an encoded pattern of either terminal kind may
        // be dropped in so its recipe can be read back (appeng/parts/reporting/PartPatternTerminal.java:105-109 keys
        // the same behaviour on the output slot of the AE2 pattern terminal).
        addSlotToContainer(new Slot(persistent, PATTERN_OUTPUT, 294, 110) {
            @Override public boolean isItemValid(ItemStack stack) {
                return stack != null && stack.getItem() instanceof ICraftingPatternItem;
            }
        });
        // The interface browser needs three pattern rows (304..356), so the player inventory moved down by 40.
        for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++)
            addSlotToContainer(new Slot(player.inventory, 9 + row * 9 + col, 170 + col * 18, 370 + row * 18));
        for (int col = 0; col < 9; col++) addSlotToContainer(new Slot(player.inventory, col, 170 + col * 18, 428) {
            @Override public boolean canTakeStack(EntityPlayer who) { return portableSlot < 0 || getSlotIndex() != portableSlot; }
            @Override public boolean isItemValid(ItemStack value) { return portableSlot < 0 || getSlotIndex() != portableSlot; }
        });
        // W59: the cache area is real inventory, so its 36 slots are registered like every other one; only the visible
        // page sits inside the window (layoutCacheSlots parks the rest). Patterns only: the area is the buffer an
        // encoded pattern waits in, not a second place to dump a stack of cobblestone.
        for (int i = 0; i < CACHE_SIZE; i++) {
            cacheSlots[i] = new Slot(persistent, CACHE_START + i, CACHE_PARKED_X, CACHE_PARKED_Y) {
                @Override public boolean isItemValid(ItemStack stack) {
                    return stack != null && stack.getItem() instanceof ICraftingPatternItem;
                }
            };
            addSlotToContainer(cacheSlots[i]);
        }
        layoutCacheSlots(expanded());
        initialized = true;
        onCraftMatrixChanged(crafting);
        // One session per host, whatever the form (the caller asked sessionFree() first, so a taken host is not
        // claimed here).
        if (!player.worldObj.isRemote) {
            host.claimSession(this);
            // The cross dimension interruption is event driven; a host that never speaks also never needs the listener.
            if ((host.caps() & TerminalHost.CAP_INTERRUPT_NOTICES) != 0) registerDimensionGuard();
        }
    }

    private static ItemStack copy(ItemStack stack) { return stack == null ? null : stack.copy(); }

    /**
     * FIXPATTERN G2: whether cache cell {@code local} is inside the window - it has to be on the current page and the
     * management area has to be folded away. This method is the one definition of "the player can see this cell":
     * {@link #layoutCacheSlots} places the slots by it and {@link #bufferPattern} refuses to write where it says no, so
     * the arithmetic of the page lives here once instead of twice, and a parked cell can never receive a pattern the
     * window does not draw.
     */
    private boolean cacheCellShown(int local, boolean folded) {
        int offset = local - cachePage * CACHE_PAGE_SIZE;
        return !folded && offset >= 0 && offset < CACHE_PAGE_SIZE;
    }

    /**
     * Places the visible page of the cache area inside the window and parks every other cache slot outside it. That is
     * what "two rows at a time" means for a container whose slots are all real: a parked slot cannot be hovered
     * (GuiContainer's hit test is a rectangle check on these two fields) and is not drawn inside the window. Nothing is
     * rebuilt, so a page step and a resize cost the same 36 assignments and no frame recomputes them.
     *
     * @param folded true while the management area is expanded, which folds the cache area away
     */
    private void layoutCacheSlots(boolean folded) {
        int base = cachePage * CACHE_PAGE_SIZE;
        for (int i = 0; i < CACHE_SIZE; i++) {
            int local = i - base;
            boolean shown = cacheCellShown(i, folded);
            cacheSlots[i].xDisplayPosition = shown ? CACHE_X + local % CACHE_COLUMNS * 18 : CACHE_PARKED_X;
            cacheSlots[i].yDisplayPosition = shown ? CACHE_Y + local / CACHE_COLUMNS * 18 : CACHE_PARKED_Y;
        }
        cacheLayout = cachePage * 2 + (folded ? 1 : 0);
    }

    /**
     * Client side mirror of the two server owned layout inputs of the cache area. The client applies the page and the
     * folded flag the snapshot carries and only when one of them moved, so a snapshot that repeats itself moves
     * nothing.
     */
    public void syncCache(int page, boolean folded) {
        page = Math.max(0, Math.min(CACHE_PAGES - 1, page));
        if (cacheLayout == page * 2 + (folded ? 1 : 0)) return;
        cachePage = page;
        layoutCacheSlots(folded);
    }

    /** Container index of the first cache slot; the cache area is always the tail of the slot list. */
    private int cacheSlotBase() { return inventorySlots.size() - CACHE_SIZE; }

    private boolean isCacheSlot(int index) { return index >= cacheSlotBase(); }

    /**
     * FIXPATTERN G2: merges into the cache cells the player can see - {@link #cacheCellShown}, the same judgement
     * {@link #layoutCacheSlots} places the slots by - and into no other cell. The area holds {@link #CACHE_SIZE} cells
     * while the window draws {@link #CACHE_PAGE_SIZE} of them, so a merge over the whole range parks the pattern where
     * nothing is drawn and the player has to page through and unexpand the management area to find it again. Whatever
     * does not fit stays in the stack for the caller to report; no invisible cell is used as an overflow.
     *
     * @return the 1-based cell of the cache area that received the first item, or 0 when no visible cell took any
     */
    private int bufferPattern(ItemStack stack) {
        boolean folded = expanded();
        int first = 0;
        for (int local = 0; local < CACHE_SIZE && stack.stackSize > 0; local++) {
            if (!cacheCellShown(local, folded)) continue;
            ItemStack cell = persistent.getStackInSlot(CACHE_START + local);
            int have = cell == null ? 0 : cell.stackSize;
            // One cell per merge: mergeItemStack takes a range and says nothing about where it wrote, and the size
            // difference of a single cell is what names the destination. The order stays the inventory order, so the
            // visible page is filled before the cell after it.
            int index = cacheSlotBase() + local;
            mergeItemStack(stack, index, index + 1, false);
            cell = persistent.getStackInSlot(CACHE_START + local);
            if (first == 0 && (cell == null ? 0 : cell.stackSize) > have) first = local + 1;
        }
        return first;
    }

    /** Value of one of the five switches (W59), read from its only storage: the host. */
    private int setting(int index) { return host.setting(SETTING_KEYS[index], SETTING_DEFAULT[index]); }

    /** True while the management area is expanded, which is what folds the cache area away. */
    private boolean expanded() { return setting(SW_EXPANDED) != 0; }

    /**
     * W59: the one write path of the five management switches. The client sends the key name and the value, the server
     * checks both against the table above and writes the host; the snapshot the client reads back is the only answer,
     * so the button state can never drift from what the server holds. Display choices only, so no permission is asked
     * for - the same rule the three sort preferences already follow.
     */
    private void writeSetting(String key, int value) {
        if (key == null) return;
        for (int i = 0; i < SETTING_KEYS.length; i++) {
            if (!SETTING_KEYS[i].equals(key)) continue;
            if (value < 0 || value > SETTING_MAX[i]) return;
            host.setSetting(key, value);
            host.markDirty();
            layoutCacheSlots(expanded());
            // P2-B2: the display switch changes which interfaces exist at all and the search switch changes which
            // queries a row is matched by, so both invalidate the W48 hit list instead of waiting for a fingerprint move.
            searchDirty = true;
            boardSignature = 0;
            return;
        }
    }

    /**
     * A2 manual delivery: the pattern of one slot goes into the interface the browser shows. The click names a
     * container slot, so the source is re-resolved against this side's own slot list - the client picks a slot, the
     * server decides whether it is one a delivery may read from, and only the encoder output (10) and the cache cells
     * (404..439) are. The selected snapshot reference is revalidated by the delivery before it writes.
     */
    private void uploadPattern(int containerSlot) {
        int index = uploadSourceIndex(containerSlot);
        if (index < 0) return;
        ItemStack stack = persistent.getStackInSlot(index);
        int state = PatternUploader.check(stack);
        if (state != PatternUploader.OK) { reportUpload(state, null); return; }
        IGridNode node = node();
        InterfaceRef target = selected();
        if (target == null) { reportUpload(PatternUploader.GONE, null); return; }
        state = PatternUploader.deposit(target, node, player, stack);
        // Only a delivery that really happened empties the source: the failure paths above and below leave the pattern
        // in the slot it was clicked in, which is the one rule every refusal shares.
        if (state == PatternUploader.OK) {
            persistent.setInventorySlotContents(index, null);
            // The pattern summary of that interface is stale from now on; the next sweep re-reads its signature, which
            // is the same bookkeeping the pattern swap of action 11 does.
            sweepStale = true;
        }
        reportUpload(state, target);
    }

    /**
     * P2-B1: the in-row delivery. The source rule, the checks and the one write are those of {@link #uploadPattern} -
     * this only takes its target from the packet instead of from the selection, so a click names the interface of the
     * row it was made on. The source slot number travels as the action text (52) and is re-resolved against this side
     * own slot list, so a packet cannot name a slot a delivery may not read from.
     */
    private void uploadPatternTo(int selection, String text) {
        int containerSlot;
        try {
            containerSlot = Integer.parseInt(text == null ? "" : text.trim());
        } catch (NumberFormatException notASlot) {
            return;
        }
        int index = uploadSourceIndex(containerSlot);
        if (index < 0) return;
        ItemStack stack = persistent.getStackInSlot(index);
        int state = PatternUploader.check(stack);
        if (state != PatternUploader.OK) { reportUpload(state, null); return; }
        InterfaceRef target = interfaceAt(selection);
        if (target == null) { reportUpload(PatternUploader.GONE, null); return; }
        state = PatternUploader.deposit(target, node(), player, stack);
        if (state == PatternUploader.OK) {
            persistent.setInventorySlotContents(index, null);
            sweepStale = true;
        }
        reportUpload(state, target);
    }

    /**
     * P2-B1: open the interface's own GUI. The three checks are the same live re-checks a delivery runs, asked one by
     * one because each answer is a different line for the player: a target that is gone and a target this player may
     * not build on are different problems. Nothing is opened unless all three hold, so a refused click leaves the
     * terminal where it is instead of replacing the window with a container that would refuse the player anyway.
     */
    private void openInterface(int selection) {
        InterfaceRef target = interfaceAt(selection);
        if (target == null) { notice(NOTICE_ERROR, "pe.ae.open_gone"); return; }
        IGridNode node = node();
        IGrid grid = node == null ? null : node.getGrid();
        if (!target.attached() || !target.onGrid(grid)) { notice(NOTICE_ERROR, "pe.ae.open_gone"); return; }
        if (!target.mayBuild(grid, player)) { notice(NOTICE_ERROR, "pe.ae.open_no_permission", target.name()); return; }
        if (!target.openGui(player)) notice(NOTICE_ERROR, "pe.ae.open_gone");
    }

    /**
     * P2-B1: the summary cell of the compressed pattern page. The stack on the cursor goes into the first free pattern
     * slot of the named interface, through {@link PatternUploader#deposit} - the one write into a pattern inventory
     * there is, so the summary cell cannot become a second path. Only one item is written and only one is taken off the
     * cursor, which is the right-click rule of the grid itself ("one"), so a stack of blanks can never turn into more
     * patterns than the player held. Any refusal leaves the cursor untouched and says why.
     */
    private void insertHeld(int selection) {
        InterfaceRef target = interfaceAt(selection);
        if (target == null) { reportInsert(PatternUploader.GONE); return; }
        ItemStack held = player.inventory.getItemStack();
        int state = PatternUploader.check(held);
        if (state != PatternUploader.OK) { reportInsert(state); return; }
        ItemStack one = single(held);
        state = PatternUploader.deposit(target, node(), player, one);
        if (state == PatternUploader.OK) {
            held.stackSize -= one.stackSize;
            player.inventory.setItemStack(held.stackSize > 0 ? held : null);
            sweepStale = true;
        }
        reportInsert(state);
    }

    /** The one line per {@link PatternUploader} answer that the summary cell speaks; the delivery lines are its own. */
    private void reportInsert(int state) {
        switch (state) {
            case PatternUploader.OK: notice(NOTICE_INFO, "pe.ae.insert_done"); break;
            case PatternUploader.FULL: notice(NOTICE_ERROR, "pe.ae.insert_full"); break;
            case PatternUploader.NO_BUILD: notice(NOTICE_ERROR, "pe.ae.insert_no_permission"); break;
            case PatternUploader.GONE: notice(NOTICE_ERROR, "pe.ae.insert_gone"); break;
            case PatternUploader.NOT_PATTERN: notice(NOTICE_WARN, "pe.ae.insert_not_pattern"); break;
            case PatternUploader.NOTHING: notice(NOTICE_WARN, "pe.ae.insert_nothing"); break;
            default: break;
        }
    }

    /**
     * The inventory index a delivery may read from, or -1 for any other slot. Answers -1 for a slot of another
     * inventory (the crafting mirrors, the result) and for an editor slot, so no click can move an arbitrary stack out
     * of the terminal and into an interface.
     */
    private int uploadSourceIndex(int containerSlot) {
        if (containerSlot < 0 || containerSlot >= inventorySlots.size()) return -1;
        Slot slot = (Slot) inventorySlots.get(containerSlot);
        if (slot.inventory != persistent) return -1;
        int index = slot.getSlotIndex();
        return index == PATTERN_OUTPUT || (index >= CACHE_START && index < INVENTORY_SIZE) ? index : -1;
    }

    /**
     * A2 automatic delivery, the second entry point of the same resolver: an encode that succeeded hands its pattern
     * to it while the upload switch ({@link #SW_UPLOAD}, default off) is set. The switch is read from the host, its only
     * storage, so the client cannot have a different opinion of it than the server has here.
     */
    private void autoUpload() {
        if (setting(SW_UPLOAD) == 0) return;
        ItemStack stack = persistent.getStackInSlot(PATTERN_OUTPUT);
        int state = PatternUploader.check(stack);
        if (state != PatternUploader.OK) return;
        IGridNode node = node();
        PatternUploader.Target target = PatternUploader.resolve(interfaceList(node), host.uploadMap(false),
                uploadKey());
        if (target.ref == null) {
            // (a) with a lost target is a refusal, not a draw: the map named one interface on purpose, so the pattern
            // stays in the encoder and the line says why. Only (c) - no match or more than one - stages, because that
            // is the answer "nobody named a target" and the cache area is where such a pattern waits.
            boolean ambiguous = target.failure == PatternUploader.AMBIGUOUS;
            if (!ambiguous && target.failure != PatternUploader.NONE_MATCH) { reportUpload(target.failure, null); return; }
            int cell = stagePattern(stack);
            // FIXPATTERN G2: the slot is cleared only after the pattern really landed in a cell the player can see, so
            // the failure path leaves slot 10 exactly as the encode wrote it and nothing is half written.
            if (cell == 0) { notice(NOTICE_ERROR, "pe.ae.upload_cache_full"); return; }
            persistent.setInventorySlotContents(PATTERN_OUTPUT, null);
            // FIXPATTERN G3: the line carries the cell, so "the cache area" is a place the player can look at instead of
            // a place he has to search for.
            if (ambiguous) notice(NOTICE_WARN, "pe.ae.upload_ambiguous", uploadKey(), target.candidates, cell);
            else notice(NOTICE_WARN, "pe.ae.upload_none", uploadKey(), cell);
            return;
        }
        state = PatternUploader.deposit(target.ref, node, player, stack);
        if (state == PatternUploader.OK) {
            persistent.setInventorySlotContents(PATTERN_OUTPUT, null);
            sweepStale = true;
        }
        reportUpload(state, target.ref);
    }

    /**
     * Staging of the ambiguous case: the pattern goes into a cell of the cache area the player can see
     * ({@link #cacheCellShown}), because a stash the window parks at (-1000,-1000) - or hides entirely while the
     * management area is expanded - is a stash the player has to go looking for. There is no invisible fallback: when no
     * visible cell takes the stack the answer is 0, the pattern stays in slot 10, and the caller reports the full cache.
     *
     * @return the 1-based cell of the cache area that received the first item, or 0 when the stack did not land
     */
    private int stagePattern(ItemStack stack) {
        // P2-B2: the cells that receive the pattern are marked as "came from ambiguity staging", so the board can draw a
        // badge on them. The mark is taken from the difference of two reads of the same 36 cells - no second inventory,
        // no slot number arithmetic - and only the cells that really changed are marked.
        ItemStack[] before = new ItemStack[CACHE_SIZE];
        ItemStack[] restore = new ItemStack[CACHE_SIZE];
        for (int i = 0; i < CACHE_SIZE; i++) {
            before[i] = persistent.getStackInSlot(CACHE_START + i);
            restore[i] = copy(before[i]);
        }
        int size = stack.stackSize;
        // FIXPATTERN G2: the visible cells are the whole destination list and the only one - the page the window is
        // showing first, and nothing behind it. A stack that does not land stays in slot 10, because the caller clears
        // that slot only on an answer above 0.
        int cell = bufferPattern(stack);
        if (stack.stackSize > 0) {
            // The failure path is all or nothing: a stack of patterns can be longer than the free visible cells, and a
            // half staged answer would leave part of it in the area while the line says the cache was full. The cells
            // go back to the content they had and the stack keeps the size it had, so slot 10 is exactly as it was.
            for (int i = 0; i < CACHE_SIZE; i++)
                if (!ItemStack.areItemStacksEqual(persistent.getStackInSlot(CACHE_START + i), restore[i]))
                    persistent.setInventorySlotContents(CACHE_START + i, copy(restore[i]));
            stack.stackSize = size;
            return 0;
        }
        for (int i = 0; i < CACHE_SIZE; i++) {
            ItemStack now = persistent.getStackInSlot(CACHE_START + i);
            if (now == null || now == before[i]) continue;
            staged[i] = now;
            stagedCount++;
        }
        return cell;
    }

    /**
     * P2-B2: the lifetime of the ambiguity badge. A marked cell keeps its badge only while it still holds the very stack
     * the staging put there: taken out, delivered, or replaced by a different pattern and the mark is gone, which is the
     * whole rule the badge states. Runs once per server tick and only while at least one cell is marked, so the steady
     * state costs one comparison of an int.
     */
    private void sweepStaged() {
        if (stagedCount == 0) return;
        stagedCount = 0;
        for (int i = 0; i < CACHE_SIZE; i++) {
            if (staged[i] == null) continue;
            ItemStack now = persistent.getStackInSlot(CACHE_START + i);
            if (now == null || !ItemStack.areItemStacksEqual(now, staged[i])) { staged[i] = null; continue; }
            stagedCount++;
        }
    }

    /**
     * P2-B2: the one and only key source of the upload map - trimmed and capped the way the board's field caps it. The
     * stored key (50), the deleted key (51) and the key a delivery is resolved by are this one string, which is what
     * makes a stored mapping mean the same thing on both sides. It reads the board's own field and nothing else: the
     * storage search box is a shipment filter of the item list and has no part in a mapping any more.
     */
    private String uploadKey() {
        String trimmed = mapKey == null ? "" : mapKey.trim();
        return trimmed.length() > PatternUploader.KEY_MAX ? trimmed.substring(0, PatternUploader.KEY_MAX) : trimmed;
    }

    /**
     * A2: "the search key of this terminal names the interface the browser shows". The ordinal travels as the index,
     * the key as the action text - the pair the rename action already uses - and the write lands in the host, which
     * owns the map. A full map refuses instead of dropping an entry that is already in use.
     */
    private void mapPut(int selection) {
        String key = uploadKey();
        if (key.isEmpty()) return;
        IGridNode node = node();
        InterfaceRef ref = interfaceAt(selection);
        if (ref == null || !ref.usable(node == null ? null : node.getGrid(), player)) return;
        int state = PatternUploader.mapPut(host.uploadMap(true), key, ref.key());
        host.markDirty();
        // The board is a cache of this map, and an entry replaced under the same key leaves its size untouched.
        mapVersion++;
        if (state == PatternUploader.MAP_STORED) notice(NOTICE_INFO, "pe.ae.upload_map_saved", key, ref.name());
        else if (state == PatternUploader.MAP_FULL) notice(NOTICE_WARN, "pe.ae.upload_map_full", PatternUploader.MAP_MAX);
    }

    /** A2: drops one key of the upload map; a key that is not there changes nothing and says nothing. */
    private void mapRemove() {
        String key = uploadKey();
        if (key.isEmpty()) return;
        if (!PatternUploader.mapRemove(host.uploadMap(false), key)) return;
        host.markDirty();
        mapVersion++;
        notice(NOTICE_INFO, "pe.ae.upload_map_removed", key);
    }

    /**
     * One line per {@link PatternUploader} answer, in the notice ring the alert strip and the interface browser both
     * read (CraftPanel.newestNotice, InterfacePanel.alert), so a delivery speaks without opening any panel. The target
     * label is only passed to the lines that name it.
     */
    private void reportUpload(int state, InterfaceRef target) {
        String name = target == null ? "" : target.name();
        switch (state) {
            case PatternUploader.OK: notice(NOTICE_INFO, "pe.ae.upload_done", name); break;
            case PatternUploader.FULL: notice(NOTICE_ERROR, "pe.ae.upload_full", name); break;
            case PatternUploader.NO_BUILD: notice(NOTICE_ERROR, "pe.ae.upload_no_permission", name); break;
            case PatternUploader.GONE: notice(NOTICE_ERROR, "pe.ae.upload_gone"); break;
            case PatternUploader.NOT_PATTERN: notice(NOTICE_WARN, "pe.ae.upload_not_pattern"); break;
            case PatternUploader.NOTHING: notice(NOTICE_WARN, "pe.ae.upload_nothing"); break;
            case PatternUploader.DUPLICATE: notice(NOTICE_WARN, "pe.ae.upload_duplicate", name); break;
            case PatternUploader.MULTIPLE: notice(NOTICE_WARN, "pe.ae.upload_multiple"); break;
            default: break;
        }
    }

    public IGridNode node() { return host.node(); }

    /** True while the host item still sits in the slot the GUI was opened from. */
    private boolean lockedSlot(int slotIndex) {
        if (portableSlot < 0 || slotIndex < 0 || slotIndex >= inventorySlots.size()) return false;
        Slot slot = (Slot) inventorySlots.get(slotIndex);
        return slot.inventory == player.inventory && slot.getSlotIndex() == portableSlot;
    }

    private boolean permission(SecurityPermissions permission) {
        IGridNode node = node();
        if (node == null || !node.isActive() || node.getGrid() == null) return false;
        ISecurityGrid security = node.getGrid().getCache(ISecurityGrid.class);
        return security != null && security.hasPermission(player, permission);
    }

    @Override public boolean canInteractWith(EntityPlayer who) {
        if (!host.stillValid(who)) return false;
        return who.worldObj.isRemote || permission(SecurityPermissions.EXTRACT) || permission(SecurityPermissions.INJECT);
    }

    @Override public void onCraftMatrixChanged(IInventory inv) {
        if (crafting == null) return;
        result.setInventorySlotContents(0, CraftingManager.getInstance().findMatchingRecipe(crafting, player.worldObj));
        if (initialized) persist();
    }

    /**
     * Copies the crafting mirrors back and writes the inventory through the host. The answer is whether the host still
     * owns that write: a portable terminal whose item has left its slot has lost the session, and closing it then hands
     * the real slots to the player instead of dropping them ({@link #dropRealSlots}).
     */
    private boolean persist() {
        if (player.worldObj.isRemote) return true;
        for (int i = 0; i < 9; i++) persistent.setInventorySlotContents(i, copy(crafting.getStackInSlot(i)));
        return host.markDirty();
    }

    @Override public void onContainerClosed(EntityPlayer who) {
        super.onContainerClosed(who);
        if (!who.worldObj.isRemote) {
            // P2-E: the registrations describe cells of a grid that ends with this session, and the alternatives cache
            // belongs to the same session; both are dropped here instead of outliving the container.
            clearPending();
            alternativeCache.clear();
            rememberCycle(-1, 0, 0, "");
            boolean owned = persist();
            host.releaseSession(this);
            // An item host that is gone cannot hold this session any more, so the eleven real slots go to the player.
            // A block or a part never reaches this: its inventory outlives every session.
            if (!owned && (host.caps() & TerminalHost.CAP_ITEM_HOST) != 0) dropRealSlots(who);
            // The container is gone: drop the future and the finished job, nothing may keep them reachable.
            discardCraft();
        }
    }

    /**
     * Hands the eleven real slots - the nine crafting mirrors, the blank patterns and the encoded pattern - to the
     * player. Vanilla answers the same situation the same way: ContainerWorkbench.onContainerClosed drops every cell
     * of its crafting grid instead of discarding it. Each slot is cleared before it is dropped, so a terminal that
     * comes back later cannot hand out a second copy, and the clearing is pushed to the save even though the host item
     * itself no longer owns a write.
     */
    private void dropRealSlots(EntityPlayer who) {
        for (int i = 0; i <= PATTERN_OUTPUT; i++) {
            ItemStack stack = persistent.getStackInSlot(i);
            if (stack == null) continue;
            persistent.setInventorySlotContents(i, null);
            who.dropPlayerItemWithRandomChoice(stack, false);
        }
        host.markDirty();
    }

    @Override public ItemStack transferStackInSlot(EntityPlayer who, int index) {
        // No side guard on this method: 1.7.10 runs the container's slotClick on the client as well
        // (PlayerControllerMP.windowClick:304-308 evaluates it locally and sends the answer as the packet's
        // clickedItem), and NetHandlerPlayServer:674-675 compares that prediction with this method's answer. A
        // client-side early return made the two answers differ on every shift click, which took the desync branch at
        // :684 - setPlayerIsPresent(false) - and from then on :673 silently dropped every click of that window while
        // the client kept predicting, so a slot could look empty on screen and still hold the item on the server.
        // What the client must not do is guarded one branch at a time below, never by refusing to answer.
        if (!canInteractWith(who) || index < 0 || index >= inventorySlots.size()) return null;
        Slot slot = (Slot) inventorySlots.get(index);
        if (!slot.getHasStack() || !slot.canTakeStack(who)) return null;
        ItemStack stack = slot.getStack(), original = stack.copy();
        if (index < 12) {
            // Exclude the held portable terminal from every merge destination, and never merge into a slot the player
            // cannot see. A2 fix: the cache area is real inventory but only its current page sits inside the window -
            // the other 18 cells are parked at -1000,-1000 (layoutCacheSlots) - so a stack that merged there would look
            // like a stack that vanished. yDisplayPosition >= 0 is exactly the "inside the window" test the window
            // itself draws by (TerminalGui skips the frame of a parked slot); every non cache slot of this container
            // passes it, so only parked cache cells are dropped from the destination list. A visible cache cell stays a
            // legitimate destination: it is where a shift clicked encoded pattern belongs.
            for (int i = 12; i < inventorySlots.size() && stack.stackSize > 0; i++) {
                Slot target = (Slot) inventorySlots.get(i);
                if (target.yDisplayPosition < 0) continue;
                if (target.isItemValid(stack)) mergeItemStack(stack, i, i + 1, false);
            }
            if (index == 9) slot.onSlotChange(stack, original);
        } else if (slot.inventory == who.inventory && AEIntegration.fluids() && TerminalFluidTransfer.contents(stack) != null && !isHostStack(stack)) {
            // The fluid move writes the cursor and the stored fluid, neither of which a client can predict, so it
            // stays server side. The answer is the same on both sides, which is what the packet comparison reads.
            if (!who.worldObj.isRemote) {
                transferFluid(null, slot.getSlotIndex(), true);
                super.detectAndSendChanges();
                refresh();
            }
            return null;
        } else if (!(stack.getItem() instanceof ICraftingPatternItem) || !storePatternInEncoder(stack)) {
            // W59: an encoded pattern the encoder slot did not take is buffered in the cache area first - that is what
            // the area is for. A click that starts in the cache skips the buffer, or it would move nothing.
            // FIXPATTERN G2: the buffer writes into the cells the window draws and into no other (:bufferPattern), so a
            // parked cell can never absorb the click. Whatever the buffer does not take stays in the slot the click
            // came from, which is one of the places the player can see, and nothing is silently parked.
            if (!isCacheSlot(index) && stack.getItem() instanceof ICraftingPatternItem) bufferPattern(stack);
            // The ME deposit this branch used to end with is gone on purpose. How much a network accepts is not a fact
            // a client can evaluate, so its bookkeeping made this method answer differently on the two sides - and the
            // desync branch suppresses the very slot sync that would repair a wrong prediction
            // (NetHandlerPlayServer:677-680 clears Container.inventoryItemStacks while sendSlotContents is muted), so a
            // guessed remainder would stay wrong until the window is reopened. A shift click therefore only moves what
            // both sides can compute for themselves: the player inventory, the encoder slot and the visible cache
            // cells. Depositing into the network is still one gesture away - pick the stack up and click the storage
            // grid (action 4) - and that path is a server action, so it needs no prediction at all. FIXINJECT puts the
            // shift click itself back on that footing: it sends one request (action 62) and books nothing here (:1087).
        }
        if (stack.stackSize == original.stackSize) {
            // FIXINJECT: nothing could be moved inside the window, so an ordinary backpack stack is the "put it into
            // the network" gesture. How much of it the network takes is not a fact either side can read here, so the
            // client only asks (action 62) and this method answers null - the answer it already gave before the
            // request existed, and the one the server gives for the same click.
            if (injectOnShift(slot, stack)) requestInject(slot.getSlotIndex());
            return null;
        }
        if (stack.stackSize == 0) slot.putStack(null); else slot.onSlotChanged();
        slot.onPickupFromSlot(who, stack);
        onCraftMatrixChanged(crafting);
        return original;
    }

    /**
     * Shift-clicked encoded pattern out of the player inventory is aimed at the encoder, not at the network: slot 10 is
     * both the encoder output and the decoder input, and AE2 hangs the "put it back to keep editing" behaviour on
     * exactly that slot (PartPatternTerminal.java:103-109 keys it on inv == pattern && slot == 1). AE2's own pattern
     * terminal routes no shift-click at all - neither ContainerPatternTerm nor ContainerMEMonitorable overrides
     * transferStackInSlot (MC's base returns null, Container.java:136) - so the redirect has to live in this container.
     * A slot that already holds a pattern is never overwritten: the click falls back to the ME injection it had before
     * this branch, so one stray shift-click cannot destroy a pattern the player is editing.
     */
    private boolean storePatternInEncoder(ItemStack stack) {
        Slot output = patternOutputSlot();
        // The slot's own isItemValid decides (it accepts ICraftingPatternItem only, the same guard AE2 puts on its
        // output slot through SlotRestrictedInput.PlacableItemType.ENCODED_PATTERN, ContainerPatternTerm.java:136-138).
        if (output == null || output.getHasStack() || !output.isItemValid(stack)) return false;
        // One item per click and the rest stays in the clicked slot: an encoded pattern stacks to 64
        // (ItemEncodedPattern.java:67), while the encoder decodes and rewrites a single one.
        // The move itself runs on both sides: the answer of this method decides whether the caller's branches run, so
        // a client that skipped it would predict a different slot than the server writes.
        output.putStack(single(stack));
        stack.stackSize--;
        // Decoded right here rather than by the next tick, exactly like a pattern dropped into slot 10 with a click
        // (:slotClick), so an encode click that arrives in the same tick already sees the recipe; the hook in
        // :detectAndSendChanges would have caught this placement as well. Server side only: decoding writes the editor
        // cells and asks for a snapshot, and only the server owns either.
        if (!player.worldObj.isRemote) syncPatternOutput();
        return true;
    }

    /** The container slot that shows the encoder output (:PATTERN_OUTPUT), found by inventory and index, not by position. */
    private Slot patternOutputSlot() {
        for (int i = 0; i < inventorySlots.size(); i++) {
            Slot slot = (Slot) inventorySlots.get(i);
            if (slot.inventory == persistent && slot.getSlotIndex() == PATTERN_OUTPUT) return slot;
        }
        return null;
    }

    /** The portable terminal hosting this GUI must never be stored into its own network. */
    private boolean isHostStack(ItemStack stack) {
        return host.owns(stack);
    }

    /**
     * FIXINJECT: whether a shift click that moved nothing inside the window is the "hand it to the network" gesture of
     * {@code slot}. Only the player's own cells qualify: the twelve terminal slots (0..11) and the thirty-six cache cells
     * are the terminal's own storage, and an encoded pattern belongs to the encoder slot and the cache buffer, which the
     * branch above has already offered it to - a pattern must never be booked as a network deposit. The host is
     * excluded for the same reason {@link #isHostStack} exists. Both sides evaluate this identically and it touches
     * neither {@code stack} nor the answer; the server repeats every check on its own ({@link #injectSlot}), so this is
     * a courtesy that saves a packet, never a gate.
     */
    private boolean injectOnShift(Slot slot, ItemStack stack) {
        return slot.inventory == player.inventory
                && !(stack.getItem() instanceof ICraftingPatternItem) && !isHostStack(stack);
    }

    /**
     * The one packet a Shift+left click sends ({@link #ACTION_SHIFT_INJECT}, carrying the inventory index of the slot
     * the click came from). The side test lives here, with the send it guards, so that nothing this decides can reach
     * the answer {@link #transferStackInSlot} gives or the stack size it books - that separation is the whole point of
     * the desync fix the action is built on.
     */
    private void requestInject(int slotIndex) {
        if (!player.worldObj.isRemote) return;
        AENetwork.channel.sendToServer(new AENetwork.Action(windowId, ACTION_SHIFT_INJECT, slotIndex,
                clientSnapshot.getInteger("version"), ""));
    }

    @Override public ItemStack slotClick(int slot, int button, int mode, EntityPlayer who) {
        if (!canInteractWith(who)) return null;
        if (lockedSlot(slot)) return null;
        ItemStack ret = super.slotClick(slot, button, mode, who);
        onCraftMatrixChanged(crafting);
        if (!who.worldObj.isRemote) {
            persist();
            // A pattern dropped into slot 10 is read back right here and not only on the next tick, so an encode
            // click that arrives in the same tick already sees the decoded recipe.
            syncPatternOutput();
        }
        return ret;
    }

    private IStorageGrid storage() {
        IGridNode node = node();
        return node == null || node.getGrid() == null ? null : node.getGrid().getCache(IStorageGrid.class);
    }

    @Override public void detectAndSendChanges() {
        super.detectAndSendChanges();
        if (!player.worldObj.isRemote) {
            resolveCraft();
            // W48: the pattern summaries of the network view are built here, because this hook runs exactly once per
            // server tick and once per player (EntityPlayerMP:247), the same cadence the view needs.
            tickInterfaceIndex();
            // Slot 10 has exactly one reader, so this hook covers a click, a terminal reopened with a pattern
            // still in the slot, and any other writer of it, without needing a second trigger.
            syncPatternOutput();
            // P2-B2: the ambiguity badges end where the staged pattern ended; one int compare while nothing is marked.
            sweepStaged();
            // P2-E H2b: the registered cells of the manual grid, at most once per MISSING_RETRY_TICKS ticks.
            tickPendingGrid();
        }
        // Structural validity decides whether the client receives a snapshot; permissions are reported inside it.
        if (!player.worldObj.isRemote && ++ticks % 10 == 0) {
            // Asked first: a session whose backing service is gone has to end, not freeze.
            if (interrupted()) return;
            if (host.stillValid(player)) refresh();
        }
    }

    /**
     * One lang key per {@link TerminalHost#FAIL_*} answer; entry 0 is unused because {@link TerminalHost#FAIL_NONE}
     * never reaches a message. Every cause names itself, so "the security terminal is gone" and "the network is
     * offline" are two different lines and not one guess.
     */
    private static final String[] INTERRUPT_KEYS = {
            "", "pe.ae.session.offline", "pe.ae.session.security_unloaded", "pe.ae.session.security_missing",
            "pe.ae.session.dimension", "pe.ae.session.host_lost"};

    /**
     * Ends a session whose host names a cause, and says why in chat: the window the player would read it on is the
     * window being closed. Only a host with {@link TerminalHost#CAP_INTERRUPT_NOTICES} is asked, so the block and part
     * forms keep their existing silent behaviour. Two consecutive checks are required before closing, so a single tick
     * of a recharging network cannot throw the player out.
     */
    private boolean interrupted() {
        int failure = (host.caps() & TerminalHost.CAP_INTERRUPT_NOTICES) == 0 ? TerminalHost.FAIL_NONE
                : host.failure(player);
        if (failure == TerminalHost.FAIL_NONE) { failureStreak = 0; return false; }
        // W59: a world change is not a transient failure - it is the one cause that never recovers, and the dimension
        // event may already have said it - so this cause ends the session on the first hit instead of the second.
        if (failure == TerminalHost.FAIL_DIMENSION) { dimensionInterrupted(); return true; }
        if (++failureStreak < 2) return false;
        failureStreak = 0;
        if (failure > 0 && failure < INTERRUPT_KEYS.length)
            player.addChatMessage(new ChatComponentTranslation(INTERRUPT_KEYS[failure]));
        if (player instanceof EntityPlayerMP) ((EntityPlayerMP) player).closeScreen();
        else player.closeScreen();
        return true;
    }

    /**
     * Says the one cross dimension line and ends the session, at most once per container: {@link DimensionGuard} and
     * the per tick check can both reach this in the same tick. Closing here is also the write back the window would
     * otherwise never get, because the client has already dropped it on the respawn packet.
     */
    void dimensionInterrupted() {
        if (dimensionNoticed || player == null) return;
        dimensionNoticed = true;
        player.addChatMessage(new ChatComponentTranslation("pe.ae.session.dimension"));
        if (player.openContainer != this) return;
        if (player instanceof EntityPlayerMP) ((EntityPlayerMP) player).closeScreen();
        else player.closeScreen();
    }

    /**
     * Second step of the craft flow. The asynchronous job is only resolved here; it is never submitted blindly any
     * more, it either becomes the confirm panel's subject or (Shift/Ctrl) starts on the automatic CPU.
     */
    private void resolveCraft() {
        CraftConfirm confirm = pendingConfirm;
        // A job that is still being computed gets twice the budget of a finished one waiting for a click.
        if (confirm != null && ++confirm.age > (confirm.state == CraftConfirm.STATE_CONFIRM ? CRAFT_TIMEOUT : CRAFT_TIMEOUT * 2)) {
            discardCraft();
            refresh();
            return;
        }
        if (pendingCraft == null || !pendingCraft.isDone()) return;
        java.util.concurrent.Future<ICraftingJob> future = pendingCraft;
        IGrid grid = pendingGrid;
        pendingCraft = null; pendingGrid = null;
        ICraftingJob job = null;
        try {
            job = future.get();
        } catch (java.util.concurrent.CancellationException ignored) {
            // A cancelled asynchronous request must not escape the server tick.
        } catch (java.util.concurrent.ExecutionException | InterruptedException ignored) {
            if (ignored instanceof InterruptedException) Thread.currentThread().interrupt();
        }
        if (confirm == null) return;
        IGridNode node = node();
        ICraftingGrid craftingGrid = job != null && !job.isSimulation() && grid != null
                && node != null && node.getGrid() == grid && canInteractWith(player)
                && permission(SecurityPermissions.CRAFT) ? grid.getCache(ICraftingGrid.class) : null;
        if (craftingGrid == null) {
            // A simulation means no pattern chain produces the item; a dead grid, a missing permission or a cache that
            // has not published its patterns yet are different answers and must not borrow that wording.
            craftHint(craftDenial(confirm.request));
            pendingConfirm = null;
            refresh();
            return;
        }
        if (confirm.autoStart) {
            PlayerSource source = new PlayerSource(player, host.actionHost());
            // prioritizePower is what AE2's own Start button passes (ContainerCraftConfirm:301-307).
            ICraftingLink link = confirm.follow ? craftingGrid.submitJob(job, null, null, true, source, true)
                    : craftingGrid.submitJob(job, null, null, true, source);
            if (link == null) notice(NOTICE_ERROR, "pe.ae.craft_failed");
            else notice(NOTICE_INFO, "pe.ae.craft_submitted", StatCollector.translateToLocal("pe.ae.cpu_auto"));
            pendingConfirm = null;
        } else {
            confirm.ready(job, grid, craftingGrid);
        }
        refresh();
    }

    /**
     * @param expectedVersion snapshot generation the clicking client had applied. It is only a sanity hint, not an
     *                        equality gate: {@link #refresh()} bumps {@code version} on every send (:877), which happens
     *                        every 10 ticks (:235) and again at the end of every action (:362), while the client adopts
     *                        the snapshot one ClientTickEvent later (ClientAENetwork:20-29). A click that races that gap
     *                        carries the previous generation, so an equality test silently dropped legitimate clicks.
     *                        A generation newer than any we sent cannot have come from this container and is rejected.
     *                        Every view lookup below re-resolves its index against the current server side view and
     *                        range checks it, which is the bound that actually protects the inventory.
     */
    public void action(int action, int index, int expectedVersion, String text) {
        if (!canInteractWith(player)) return;
        if (action == 9 || action == 10 || action == ACTION_FLUID_DROP) {
            // Echo the request id after the cursor and inventory packets. A delayed reply to a timed-out
            // click must never release the next click's queued placement. Older clients send just "all" or "".
            boolean batch = "all".equals(text) || text.startsWith("all:");
            int requestId = 0;
            int separator = text.indexOf(':');
            if (separator >= 0) {
                try {
                    requestId = Integer.parseInt(text.substring(separator + 1));
                } catch (NumberFormatException ignored) {
                    return;
                }
            }
            if (action == 10) {
                transferFluid(null, -1, batch);
            } else if (expectedVersion == version && index >= 0 && index < fluidView.size()) {
                if (action == 9) transferFluid(fluidView.get(index), -1, batch);
                else takeFluidDrop(index, batch);
            }
            ((EntityPlayerMP) player).updateHeldItem();
            super.detectAndSendChanges();
            fluidClickAck = requestId;
            refresh();
            return;
        }
        if (expectedVersion > version) return;
        // Grid indices name the snapshot the player actually saw. A changed repository must be refreshed first.
        if (expectedVersion != version && (action == 5 || action == 11 || action == 13
                || action == ACTION_INTERFACE_UPLOAD || action == ACTION_INTERFACE_INSERT || action == ACTION_UPLOAD_PATTERN
                || action == ACTION_MAP_PUT || action == ACTION_MULTIPLY_PATTERNS
                || action == ACTION_TAKE_STACK || action == ACTION_EXTRACT_HALF
                || action == ACTION_CRAFT_AUTO || action == ACTION_CRAFT_FOLLOW)) {
            refresh();
            return;
        }
        if (action == 0) { search = text.length() > 64 ? text.substring(0, 64) : text; fluidPage = 0; itemPage = 0; }
        // The pager is additive instead of a step: the wheel and the arrows send +-1, while Home/End send a huge index
        // and let the clamp below (and refresh's own page clamp) put it on the first or the last page.
        else if (action == 1) itemPage = Math.max(0, itemPage + index);
        // The two channels are one list now, so the old fluid pager is the same pager: an old client that still sends 2
        // moves the merged page instead of a page nothing reads any more.
        else if (action == 2) itemPage = Math.max(0, itemPage + index);
        else if (action == 3) interfacePage = Math.max(0, Math.min(interfacePages() - 1, interfacePage + Integer.signum(index)));
        else if (action == 4 || action == ACTION_DEPOSIT_ONE) {
            if (!permission(SecurityPermissions.INJECT)) return;
            IStorageGrid storage = storage();
            ItemStack held = player.inventory.getItemStack();
            if (storage != null && held != null && !isHostStack(held)) {
                ItemStack offered = action == ACTION_DEPOSIT_ONE ? single(held) : held.copy();
                IAEItemStack left = storage.getItemInventory().injectItems(AEItemStack.create(offered), Actionable.MODULATE, new PlayerSource(player, host.actionHost()));
                int accepted = offered.stackSize - (left == null ? 0 : (int) left.getStackSize());
                held.stackSize -= accepted;
                player.inventory.setItemStack(held.stackSize > 0 ? held : null);
            }
        } else if (action == ACTION_SHIFT_INJECT) injectSlot(index);
        else if (action == 5) extractItem(index, false);
        else if (action == ACTION_TAKE_STACK) takeStack(index);
        else if (action == ACTION_EXTRACT_HALF) extractItem(index, true);
        else if (action == ACTION_REFILL_BLANKS) refillBlanks();
        else if (action == ACTION_SELECT_INTERFACE) {
            select(interfaces.isEmpty() ? 0 : interfaceIndex + Integer.signum(index));
            interfacePage = 0;
        }
        // AE2FC's Encode action carries the two modifiers in its text (CPacketFluidPatternTermBtns:133-139): "0" is
        // the plain encode these two buttons have always sent, "1" moves the written pattern into the inventory and "3"
        // does the same while swallowing the rest of the blank stack. An absent or unknown text is the plain encode, so
        // an old client (or a stale packet) keeps the behaviour it had before this round.
        else if (action == 6 || action == 7) encode(action == 6, false, deliveryOf(text));
        else if (action == 8 || action == 12) {
            if (index >= 0 && index < INPUT_SIZE) setGhost(INPUT_START + index, action == 12);
        }
        else if (action == ACTION_FLUID_INVENTORY && index >= 0 && index < player.inventory.mainInventory.length
                && index != portableSlot) transferFluid(null, index, true);
        else if (action == 11 && index >= 0 && index < INTERFACE_PAGE_SIZE && permission(SecurityPermissions.BUILD)) {
            // The index addresses the visible page cell of the selected interface; the server owns the page.
            IGridNode node = node();
            InterfaceRef ref = selected();
            if (ref == null || !ref.usable(node == null ? null : node.getGrid(), player)) { refresh(); return; }
            IInventory inv = ref.patterns();
            int slot = interfacePage * INTERFACE_PAGE_SIZE + index;
            if (inv == null || slot < 0 || slot >= inv.getSizeInventory()) { refresh(); return; }
            if (ref.dynamicRows()) {
                if (ChamberPatternSlots.click(inv, slot, text, player.inventory, ref::replace)) sweepStale = true;
            } else {
                ItemStack held = player.inventory.getItemStack();
                ItemStack existing = inv.getStackInSlot(slot);
                if ("take".equals(text) && held == null && existing != null) {
                    ItemStack remainder = existing.copy();
                    player.inventory.addItemStackToInventory(remainder);
                    inv.setInventorySlotContents(slot, remainder.stackSize > 0 ? remainder : null);
                    ref.host.markDirty();
                    sweepStale = true;
                } else if ("one".equals(text) && held != null && held.getItem() instanceof ICraftingPatternItem
                        && existing == null) {
                    inv.setInventorySlotContents(slot, single(held));
                    if (--held.stackSize <= 0) {
                        player.inventory.setItemStack(null);
                    }
                    ref.host.markDirty();
                    sweepStale = true;
                } else if (!"take".equals(text) && !"one".equals(text)
                        && (held == null || held.getItem() instanceof appeng.api.implementations.ICraftingPatternItem)) {
                    player.inventory.setItemStack(inv.getStackInSlot(slot));
                    inv.setInventorySlotContents(slot, held);
                    ref.host.markDirty();
                    // W48: the summary of this interface is stale from now on; the next sweep re-reads its signature.
                    sweepStale = true;
                }
            }
        }
        else if (action == 13 || action == ACTION_CRAFT_AUTO || action == ACTION_CRAFT_FOLLOW)
            beginCraft(index, text, action != 13, action == ACTION_CRAFT_FOLLOW);
        else if (action == ACTION_CRAFT_CONFIRM) submitCraft(index);
        else if (action == ACTION_CRAFT_CANCEL) discardCraft();
        // P2-F: the toggle of the status face. Refused while an order is pending instead of queued behind it: the
        // order owns the panel, and a toggle that outlived it would reopen the panel on a face the click never saw.
        else if (action == ACTION_CRAFT_STATUS) { if (pendingConfirm == null) statusView = !statusView; }
        else if (action == ACTION_CRAFT_IMPOSSIBLE)
            craftHint(craftDenial(index >= 0 && index < itemView.size() ? itemView.get(index) : null));
        else if (action == ACTION_PLAN_PAGE) pagePlan("c".equals(text), index);
        else if (action == 14) inputPage = clampPage(inputPage + Integer.signum(index));
        else if (action == 15) outputPage = clampPage(outputPage + Integer.signum(index), OUTPUT_PAGE_COUNT);
        else if (action == 16) {
            if (index >= 0 && index < OUTPUT_SIZE) setGhost(OUTPUT_START + index, "fluid".equals(text));
        }
        else if (action == ACTION_ENCODE_NC) encode(false, true, deliveryOf(text));
        else if (action == ACTION_SET_NC_GHOST) setNcGhost(index);
        else if (action == 17) {
            if (index >= 0 && index < INPUT_SIZE) scaleGhost(INPUT_START + index, text);
        }
        else if (action == 18) {
            if (index >= 0 && index < OUTPUT_SIZE) scaleGhost(OUTPUT_START + index, text);
        }
        else if (action == ACTION_MARK_GHOST) markGhost(index, text);
        else if (action == ACTION_FILL_CRAFTING) fillCrafting(text);
        else if (action == ACTION_FILL_INPUTS) fillInputs(text);
        else if (action == ACTION_FILL_OUTPUTS) fillOutputs(text);
        else if (action == ACTION_OPTIMIZE_PATTERNS) optimizePatterns();
        else if (action == ACTION_ENCODER_CLEAR) clearEncoder();
        else if (action == ACTION_ENCODER_SCALE) scaleEncoder(text);
        else if (action == ACTION_RENAME_INTERFACE) renameInterface(index, text);
        else if (action == ACTION_MULTIPLY_PATTERNS) multiplyPatterns(index, text);
        else if (action == ACTION_TELEPORT_INTERFACE) teleportInterface(index);
        else if (action == ACTION_INTERFACE_SEARCH) applySearch(index, text);
        // W59: the cache area and the five switches. Neither needs a permission: the page shows real slots the player
        // already owns, and the switches are display choices of this terminal (the sort preferences above are the same
        // kind of thing).
        else if (action == ACTION_CACHE_PAGE) {
            int page = Math.max(0, Math.min(CACHE_PAGES - 1, cachePage + Integer.signum(index)));
            if (page != cachePage) {
                cachePage = page;
                layoutCacheSlots(expanded());
            }
        }
        else if (action == ACTION_MANAGEMENT_SETTING) writeSetting(text, index);
        // A2: the delivery loop. 49 needs BUILD on the target (the write goes into an interface of the network), the
        // two map operations need nothing but a live interface in the browser list, like the view preferences above.
        else if (action == ACTION_UPLOAD_PATTERN) uploadPattern(index);
        else if (action == ACTION_MAP_PUT) mapPut(index);
        else if (action == ACTION_MAP_REMOVE) mapRemove();
        // P2-B2: the text of the board's key field, mirrored the way action 0 mirrors the storage search field.
        else if (action == ACTION_MAP_KEY) {
            mapKey = text == null ? ""
                    : text.length() > PatternUploader.KEY_MAX ? text.substring(0, PatternUploader.KEY_MAX) : text;
        }
        // P2-CD: the batch tools and the two attribute flags of the editor. All three write editor state the server
        // owns, so all three travel; none of them may be answered on the client alone.
        else if (action == ACTION_OUTPUT_ROTATE) rotateOutputs();
        else if (action == ACTION_REDUCE_RATIO) reduceRatio();
        else if (action == ACTION_ENCODER_ATTR) setEncoderAttr(index, "1".equals(text));
        // AE2FC alignment: the click that applies the fluid-prioritize order over both ghost regions (:sortEncoderFluids).
        else if (action == ACTION_ENCODER_PRIORITIZE) sortEncoderFluids();
        // AE2 alignment: a right click on a ghost cell, whose outcome depends on the cursor stack (:ghostRightClick).
        else if (action == ACTION_GHOST_RIGHT) ghostRightClick(index);
        else if (action == ACTION_ENCODER_UNDO) undoEncoder();
        else if (action == ACTION_GHOST_NC_TOGGLE) toggleGhostNc(index);
        else if (action == ACTION_TOGGLE_PIN) togglePin(index);
        else if (action == ACTION_ENCODER_COPY) copyEditor();
        else if (action == ACTION_ENCODER_PASTE) pasteEditor();
        else if (action == ACTION_RENAME_PATTERN) renamePattern(index, text);
        else if (action == ACTION_ESSENTIA_TRANSFER) transferEssentia(index);
        // P2-E: the two NEI gestures of the encoder column, right after the three P2-CD tools of the same column.
        else if (action == ACTION_CYCLE_GHOST) cycleGhost(index, text);
        else if (action == ACTION_PULL_RECIPE) pullRecipe(text);
        // P2-B1: the three in-row buttons of the interface browser.
        else if (action == ACTION_INTERFACE_UPLOAD) uploadPatternTo(index, text);
        else if (action == ACTION_INTERFACE_OPEN) openInterface(index);
        else if (action == ACTION_INTERFACE_INSERT) insertHeld(index);
        // Display preferences: an out of range value keeps the old one instead of being coerced, so a broken client
        // cannot leave the view in a state its own buttons can no longer step out of.
        else if (action == ACTION_SORT_BY) {
            sortBy = choice(text, SORT_NAME, SORT_MOD, sortBy);
            saveViewPrefs();
        }
        else if (action == ACTION_SORT_DIR) {
            int dir = choice(text, -1, 1, sortDir);
            if (dir != 0) {
                sortDir = dir;
                saveViewPrefs();
            }
        }
        else if (action == ACTION_TYPE_FILTER) {
            typeFilter = choice(text, TYPE_ALL, TYPE_ESSENTIA, typeFilter);
            saveViewPrefs();
        }
        persist(); refresh(); detectAndSendChanges();
        if (player instanceof EntityPlayerMP) ((EntityPlayerMP) player).updateHeldItem();
    }

    /**
     * FIXINJECT: the server side of action {@link #ACTION_SHIFT_INJECT} - the stack in one of the player's own inventory
     * slots goes into the network and whatever the network refuses stays in that slot. The index the client sent is a
     * hint and nothing else: the permission, the grid, the slot content and the host check are all re-read here, so a
     * forged or stale packet can neither inject without INJECT nor push the hosting terminal into its own network.
     *
     * <p>The remainder is written back by count, never by injecting twice: a network that takes nothing
     * ({@code remaining == stackSize}) leaves the slot object untouched, a full acceptance clears the slot, and a
     * partial one sets the size the network left behind. A remainder larger than what was offered cannot happen, and it
     * would be a duplication, so it is refused rather than written. The refresh and the slot sync the client needs are
     * not repeated here: every branch of {@link #action} closes with {@code persist()}, {@code refresh()} and
     * {@code detectAndSendChanges()} (:1479), which is what publishes the new slot content.</p>
     */
    private void injectSlot(int slotIndex) {
        if (!permission(SecurityPermissions.INJECT)) return;
        IStorageGrid storage = storage();
        if (slotIndex < 0 || slotIndex >= player.inventory.mainInventory.length) return;
        ItemStack stack = player.inventory.mainInventory[slotIndex];
        if (storage == null || stack == null || isHostStack(stack)) return;
        // The copy is what travels, so the slot keeps its own stack (and its NBT) whatever injectItems does with the
        // argument; the returned leftover is the only number either side books.
        IAEItemStack left = storage.getItemInventory().injectItems(AEItemStack.create(stack.copy()),
                Actionable.MODULATE, new PlayerSource(player, host.actionHost()));
        int remaining = left == null ? 0 : (int) left.getStackSize();
        if (remaining <= 0) player.inventory.mainInventory[slotIndex] = null;
        else if (remaining < stack.stackSize) stack.stackSize = remaining;
    }

    /**
     * Restores the three view preferences of the player this container belongs to. A stored value that none of the
     * buttons can produce falls back to the field default, so an edited save cannot leave the view in a state its own
     * buttons never step out of; a save without the keys keeps those defaults and logs nothing. Nothing is read on the
     * client, where the entity data of the local player is empty anyway: the GUI paints these three from the snapshot
     * (StoragePanel:173-185 reads "sortBy", "sortDir" and "typeFilter"), which the server fills at :2010.
     */
    private void loadViewPrefs() {
        if (!(player instanceof EntityPlayerMP)) return;
        NBTTagCompound root = player.getEntityData();
        // getCompoundTag throws a ReportedException on a hand edited key of another type, so the type is checked first.
        if (!root.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) return;
        NBTTagCompound data = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        int by = data.getInteger(PREF_SORT_BY);
        if (by >= SORT_NAME && by <= SORT_MOD) sortBy = by;
        int dir = data.getInteger(PREF_SORT_DIR);
        if (dir == -1 || dir == 1) sortDir = dir;
        int filter = data.getInteger(PREF_TYPE_FILTER);
        if (filter >= TYPE_ALL && filter <= TYPE_ESSENTIA) typeFilter = filter;
    }

    /** Writes the three view preferences into the player, so the next terminal of any kind opens on them. */
    private void saveViewPrefs() {
        if (!(player instanceof EntityPlayerMP)) return;
        NBTTagCompound root = player.getEntityData();
        NBTTagCompound data;
        if (root.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) {
            data = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        } else {
            // A missing key yields a detached compound (NBTTagCompound:330-340), so the fresh one is attached first.
            data = new NBTTagCompound();
            root.setTag(EntityPlayer.PERSISTED_NBT_TAG, data);
        }
        data.setInteger(PREF_SORT_BY, sortBy);
        data.setInteger(PREF_SORT_DIR, sortDir);
        data.setInteger(PREF_TYPE_FILTER, typeFilter);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Pinned items (Ctrl+left click on the storage grid)
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Pinned items: a per-player shortlist that floats to the top of the repository whatever the sort is. It uses the
     * same storage as the three view preferences - the player's own persisted tag - so a pin follows the player from
     * one terminal to the next and survives a relog, exactly like the sort does. AE2 rv3 has the same idea (a pinned
     * row of {@code SlotME} whose {@code isPin()} is set, AEBaseGui:566-590), but its pins are a separate slot row; here
     * they are a sort key and a corner mark, which costs no window space.
     *
     * <p>The identity is the item's definition (id + damage + tag) and nothing else - one set at a time is a cheap
     * membership test inside the sort comparator, and the payload that stores it is the compressed stack list every
     * other persistent list of this class already uses.</p>
     */
    private static final String PREF_PINS = "pe_ae_pins";
    /** Entries one shortlist may hold; a pin board longer than this would be a second search field. */
    private static final int PIN_MAX = 64;
    private final List<ItemStack> pins = new ArrayList<>();

    private void loadPins() {
        pins.clear();
        if (!(player instanceof EntityPlayerMP)) return;
        NBTTagCompound root = player.getEntityData();
        if (!root.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) return;
        String text = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG).getString(PREF_PINS);
        List<ItemStack> stored = decodeStacks(text, PIN_MAX);
        if (stored == null) return;
        for (ItemStack stack : stored) if (stack != null && pins.size() < PIN_MAX) pins.add(stack);
    }

    private void savePins() {
        if (!(player instanceof EntityPlayerMP)) return;
        NBTTagCompound root = player.getEntityData();
        NBTTagCompound data;
        if (root.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) {
            data = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        } else {
            data = new NBTTagCompound();
            root.setTag(EntityPlayer.PERSISTED_NBT_TAG, data);
        }
        data.setString(PREF_PINS, payload(pins));
    }

    /**
     * Identities of the pinned items, for the membership test the sort and the snapshot both need. No copies are made:
     * AE2's identity for a stack is its definition, and {@code AEItemStack.hashCode} and {@code equals} both work on the
     * definition alone (AEItemStack.java:426-433), so a plain set of the stored stacks answers "is this the same item"
     * for a stack of any size - which matters, because the sort comparator asks it O(n log n) times.
     */
    private Set<IAEItemStack> pinSet() {
        Set<IAEItemStack> set = new HashSet<>();
        for (ItemStack stack : pins) {
            IAEItemStack key = AEItemStack.create(stack);
            if (key != null) set.add(key);
        }
        return set;
    }

    /** Ctrl+left click on one row of the repository: pin it, or unpin it when it already is. */
    private void togglePin(int index) {
        if (!(player instanceof EntityPlayerMP) || index < 0 || index >= itemView.size()) return;
        IAEItemStack view = itemView.get(index);
        if (view == null || view.getItemStack() == null) return;
        for (int i = 0; i < pins.size(); i++) {
            IAEItemStack key = AEItemStack.create(pins.get(i));
            if (key == null || !key.equals(view)) continue;
            pins.remove(i);
            savePins();
            player.addChatMessage(new ChatComponentTranslation("pe.ae.pin_removed", view.getItemStack().getDisplayName()));
            return;
        }
        if (pins.size() >= PIN_MAX) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.pin_full", PIN_MAX));
            return;
        }
        pins.add(single(view.getItemStack()));
        savePins();
        player.addChatMessage(new ChatComponentTranslation("pe.ae.pin_added", view.getItemStack().getDisplayName()));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Editor clipboard (Ctrl+C / Ctrl+V)
    // ---------------------------------------------------------------------------------------------------------------

    private static final String PREF_CLIPBOARD = "pe_ae_pattern_clip";

    /**
     * Copies the whole editing column - both ghost regions and the not-consumed row - into one compressed payload on
     * the player, which is what makes it usable across terminals and across sessions: build a recipe once, paste it into
     * the next pattern without going through NEI again. The encode slot and the blank slot are not part of it (they are
     * items the player owns, not editor state), and neither is the 3x3 grid, which NEI already fills.
     */
    private void copyEditor() {
        if (!fillable()) return;
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < INPUT_SIZE; i++) stacks.add(persistent.getStackInSlot(INPUT_START + i));
        for (int i = 0; i < OUTPUT_SIZE; i++) stacks.add(persistent.getStackInSlot(OUTPUT_START + i));
        for (int i = 0; i < NC_SIZE; i++) stacks.add(persistent.getStackInSlot(NC_START + i));
        String text = payload(stacks);
        if (text.isEmpty()) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.clip_too_big"));
            return;
        }
        if (!(player instanceof EntityPlayerMP)) return;
        NBTTagCompound root = player.getEntityData();
        NBTTagCompound data;
        if (root.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) {
            data = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        } else {
            data = new NBTTagCompound();
            root.setTag(EntityPlayer.PERSISTED_NBT_TAG, data);
        }
        data.setString(PREF_CLIPBOARD, text);
        int used = 0;
        for (ItemStack stack : stacks) if (stack != null) used++;
        player.addChatMessage(new ChatComponentTranslation("pe.ae.clip_copied", used));
    }

    /**
     * Left click with an empty hand on a fluid cell of the storage area: hand the fluid out as its drop item.
     *
     * <p>This only works while AE2FC's fluid discretizer is on the grid. The discretizer is an item-channel handler that
     * mirrors every stored fluid as a drop ({@code TileFluidDiscretizer:56-63, 183-208}), so an ordinary item extraction
     * is all that is needed here - this mod never fabricates drops, it asks the network for them. Without the machine the
     * item channel has nothing to give, so the click says which machine is missing instead of doing nothing silently.</p>
     *
     * <p><b>Amounts.</b> One drop is <b>1 mB</b>, not a bucket: the drop item carries the amount in its stack size and
     * says so itself ({@code ItemFluidDrop.getFluidStack} builds {@code new FluidStack(fluid, stack.stackSize)} and the
     * tooltip reads "%s, 1 mB"). A plain click therefore takes one drop, and Shift takes one <em>stack</em> of them -
     * capped by the item's own limit, never by a literal 64, because InfiniStack raises that limit (the same rule the
     * item clicks already follow in {@link #extractItem}).</p>
     *
     * <p>A container in the cursor is not this path at all: that is the fluid channel's own transfer
     * ({@link #transferFluid}) and keeps working without any discretizer - which is exactly the rule the merged area
     * has to express.</p>
     */
    private void takeFluidDrop(int index, boolean batch) {
        if (!AEIntegration.fluids() || index < 0 || index >= fluidView.size()) return;
        if (player.inventory.getItemStack() != null) return;
        IStorageGrid storage = storage();
        if (storage == null || storage.getItemInventory() == null) return;
        if (!permission(SecurityPermissions.EXTRACT)) return;
        if (!FluidBridge.hasDiscretizer(node())) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.drop_needs_discretizer"));
            return;
        }
        IAEFluidStack fluid = fluidView.get(index);
        if (fluid == null || fluid.getFluidStack() == null) return;
        long wanted = Math.min(fluid.getStackSize(), batch ? dropStackLimit(fluid) : 1L);
        if (wanted <= 0) return;
        IAEItemStack request = FluidBridge.drop(fluid, wanted);
        if (request == null) return;
        IAEItemStack got = storage.getItemInventory().extractItems(request, Actionable.MODULATE,
                new PlayerSource(player, host.actionHost()));
        if (got == null || got.getStackSize() <= 0 || got.getItemStack() == null) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.drop_none"));
            return;
        }
        player.inventory.setItemStack(got.getItemStack());
    }

    /**
     * How many drops one Shift+click may take: the drop item's own stack limit. Never a constant - the pack raises stack
     * sizes above 64 (InfiniStack), and the item is the only authority on what one "group" is here.
     */
    private static long dropStackLimit(IAEFluidStack fluid) {
        IAEItemStack sample = FluidBridge.drop(fluid, 1);
        if (sample == null || sample.getItemStack() == null) return 1;
        return Math.max(1, sample.getItemStack().getMaxStackSize());
    }

    /**
     * The essentia half of the storage grid: one click on an aspect row moves essentia between the network's fluid
     * channel and the container the player is holding. The whole exchange lives in {@link EssentiaBridge}, which is the
     * only class allowed to name a Thaumic Energistics or Thaumcraft type, so this method never links against TE.
     *
     * <p>The two directions are decided by the cursor item, exactly like the fluid path: a container with essentia in it
     * goes into the network, an empty whitelisted container is filled from it.</p>
     */
    private void transferEssentia(int index) {
        if (!AEIntegration.essentia() || index < 0 || index >= fluidView.size()) return;
        IStorageGrid grid = storage();
        IMEMonitor<IAEFluidStack> fluids = grid == null ? null : grid.getFluidInventory();
        if (fluids == null) return;
        IAEFluidStack selected = fluidView.get(index);
        if (selected == null || selected.getFluidStack() == null) return;
        ItemStack held = player.inventory.getItemStack();
        if (held == null || held.stackSize <= 0) return;
        EssentiaBridge.Outcome outcome = EssentiaBridge.transfer(fluids,
                new PlayerSource(player, host.actionHost()), single(held), selected,
                permission(SecurityPermissions.INJECT), permission(SecurityPermissions.EXTRACT));
        if (outcome.result != null) replaceHeld(held, outcome.result);
        player.addChatMessage(new ChatComponentTranslation(outcome.key, outcome.args));
    }

    /** Consumes one unit of the cursor stack and hands the converted item over; leftover goes to the inventory. */
    private void replaceHeld(ItemStack held, ItemStack result) {
        held.stackSize--;
        if (held.stackSize <= 0) {
            player.inventory.setItemStack(result);
        } else {
            player.inventory.setItemStack(held);
            if (!player.inventory.addItemStackToInventory(result) && result.stackSize > 0)
                player.dropPlayerItemWithRandomChoice(result, false);
        }
        player.inventory.markDirty();
    }

    /**
     * Renames one encoded pattern: the display name of the item, nothing about the pattern itself. The target is the
     * encoder's output slot or a cache cell - the two places a pattern sits in this window - and only a stack that
     * really is an encoded pattern is touched, so a stray index cannot rename an item the player keeps somewhere else.
     * An empty text restores the plain item name, which is how a rename is undone.
     */
    private void renamePattern(int slot, String text) {
        if (!fillable() || slot < 0) return;
        boolean allowed = slot == PATTERN_OUTPUT || slot >= CACHE_START && slot < CACHE_START + CACHE_SIZE;
        if (!allowed) return;
        ItemStack stack = persistent.getStackInSlot(slot);
        if (stack == null || !(stack.getItem() instanceof ICraftingPatternItem)) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.rename_pattern_empty"));
            return;
        }
        String name = text == null ? "" : text.trim();
        ItemStack renamed = stack.copy();
        renamed.setStackDisplayName(name.isEmpty() ? stack.getDisplayName() : name);
        // An empty text means "drop the custom name", and 1.7.10 has no unset: the display tag carries the name, so the
        // key is removed from a copy instead.
        if (name.isEmpty()) {
            NBTTagCompound tag = renamed.getTagCompound();
            if (tag != null && tag.hasKey("display", 10)) {
                NBTTagCompound display = (NBTTagCompound) tag.getCompoundTag("display").copy();
                display.removeTag("Name");
                tag = (NBTTagCompound) tag.copy();
                if (display.hasNoTags()) tag.removeTag("display");
                else tag.setTag("display", display);
                renamed.setTagCompound(tag.hasNoTags() ? null : tag);
            }
        }
        persistent.setInventorySlotContents(slot, renamed);
        player.addChatMessage(new ChatComponentTranslation("pe.ae.rename_pattern_done", renamed.getDisplayName()));
    }

    /** The paste half: the payload replaces the three regions, and the edit before it stays one Ctrl+Z away. */
    private void pasteEditor() {
        if (!fillable() || !(player instanceof EntityPlayerMP)) return;
        NBTTagCompound root = player.getEntityData();
        if (!root.hasKey(EntityPlayer.PERSISTED_NBT_TAG, 10)) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.clip_empty"));
            return;
        }
        String text = root.getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG).getString(PREF_CLIPBOARD);
        List<ItemStack> stacks = decodeStacks(text, INPUT_SIZE + OUTPUT_SIZE + NC_SIZE);
        if (stacks == null) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.clip_empty"));
            return;
        }
        pushUndo();
        // The three regions are contiguous from INPUT_START (11..266, 267..394, 395..403), which is what EDITOR_END
        // marks the end of, so the paste is one loop over the editor.
        for (int i = 0; i < INPUT_SIZE + OUTPUT_SIZE + NC_SIZE; i++)
            persistent.setInventorySlotContents(INPUT_START + i,
                    i < stacks.size() ? stacks.get(i) : null);
        int used = 0;
        for (int i = 0; i < INPUT_SIZE + OUTPUT_SIZE + NC_SIZE; i++)
            if (persistent.getStackInSlot(INPUT_START + i) != null) used++;
        player.addChatMessage(new ChatComponentTranslation("pe.ae.clip_pasted", used));
    }

    private boolean fillable() {
        return permission(SecurityPermissions.BUILD) || permission(SecurityPermissions.CRAFT);
    }

    /**
     * Right click takes half a stack when the network holds a stack or more, and half of what is left (rounded up,
     * never below one) otherwise. The stack size is the item's own limit, which InfiniStack raises above 64.
     */
    static int halfAmount(long available, int maxStack) {
        if (available <= 0) return 0;
        int stack = Math.max(1, maxStack);
        if (available >= stack) return Math.max(1, stack / 2);
        return (int) Math.max(1, (available + 1) / 2);
    }

    /** Shared extraction for the left click (a full stack) and the right click (half). */
    private void extractItem(int index, boolean half) {
        if (index < 0 || index >= itemView.size()) return;
        if (!permission(SecurityPermissions.EXTRACT) || player.inventory.getItemStack() != null) return;
        IStorageGrid storage = storage();
        if (storage == null) return;
        IAEItemStack available = itemView.get(index);
        int maxStack = available.getItemStack().getMaxStackSize();
        long wanted = half ? halfAmount(available.getStackSize(), maxStack)
                : Math.min(available.getStackSize(), maxStack);
        if (wanted <= 0) return;
        IAEItemStack request = available.copy();
        request.setStackSize(wanted);
        IAEItemStack got = storage.getItemInventory().extractItems(request, Actionable.MODULATE, new PlayerSource(player, host.actionHost()));
        if (got != null) {
            player.inventory.setItemStack(got.getItemStack());
        }
    }

    /**
     * Shift + left click: the same stack the plain left click takes, but straight into the backpack instead of the
     * cursor. The insertion order is MC's own - storePartialItemStack merges into an equal stack first and only then
     * takes an empty slot (InventoryPlayer.java:261-303, reached through addItemStackToInventory, :394-430) - and the
     * free space is measured before anything is extracted, so a full backpack stops the click instead of letting part
     * of the stack fall on the ground. The extraction is the same single MODULATE call the cursor path uses
     * (IMEInventory.java:50-57); whatever the network refuses is simply not taken.
     */
    private void takeStack(int index) {
        if (index < 0 || index >= itemView.size()) return;
        if (!permission(SecurityPermissions.EXTRACT)) return;
        IStorageGrid storage = storage();
        if (storage == null) return;
        IAEItemStack available = itemView.get(index);
        ItemStack sample = available.getItemStack();
        if (sample == null) return;
        int maxStack = Math.max(1, sample.getMaxStackSize());
        long wanted = Math.min(available.getStackSize(), maxStack);
        if (wanted <= 0) return;
        int space = room(sample, (int) Math.min(Integer.MAX_VALUE, wanted));
        if (space <= 0) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.backpack_full"));
            return;
        }
        IAEItemStack request = available.copy();
        request.setStackSize(space);
        IAEItemStack got = storage.getItemInventory().extractItems(request, Actionable.MODULATE, new PlayerSource(player, host.actionHost()));
        if (got == null || got.getStackSize() <= 0 || got.getItemStack() == null) return;
        ItemStack move = got.getItemStack();
        if (player.inventory.addItemStackToInventory(move)) return;
        // The backpack took only part of it, which the room check above should have prevented: the rest goes back into
        // the network, and only a network that refuses it as well leaves it on the ground - never voided.
        if (move.stackSize > 0) {
            IAEItemStack refused = storage.getItemInventory().injectItems(AEItemStack.create(move), Actionable.MODULATE,
                    new PlayerSource(player, host.actionHost()));
            if (refused != null && refused.getStackSize() > 0 && refused.getItemStack() != null)
                player.dropPlayerItemWithRandomChoice(refused.getItemStack(), false);
        }
    }

    /** Free space for {@code sample} in the backpack: equal stacks first, then empty slots, capped at {@code limit}. */
    private int room(ItemStack sample, int limit) {
        int total = 0;
        ItemStack[] slots = player.inventory.mainInventory;
        for (int i = 0; i < slots.length && total < limit; i++) {
            ItemStack slot = slots[i];
            if (slot == null) { total += limit; continue; }
            if (!slot.isStackable() || slot.getItem() != sample.getItem() || slot.getItemDamage() != sample.getItemDamage()
                    || !ItemStack.areItemStackTagsEqual(slot, sample)) continue;
            total += Math.max(0, limit - slot.stackSize);
        }
        return Math.min(total, limit);
    }

    /** Craft amount typed into the GUI panel; AE2 caps the request at an int per AEItemStack, so does this. */
    private static long craftAmount(String text) {
        try {
            return Math.max(1, Math.min(Integer.MAX_VALUE, Long.parseLong(text.trim())));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    /** Reasons a craft request cannot open; each has its own key instead of one misleading hint (panel alert strip). */
    private static final int CRAFT_OFFLINE = 1, CRAFT_NO_PERMISSION = 2, CRAFT_NO_GRID = 3, CRAFT_NO_PATTERN = 4;
    private static final String[] CRAFT_HINTS = { "", "pe.ae.craft_offline", "pe.ae.craft_no_permission",
            "pe.ae.craft_grid_missing", "pe.ae.craft_impossible" };

    /**
     * AE2's own "can this be crafted" answer, which is a flag on the storage entry and not a query to the crafting
     * cache: every pattern output the grid can produce is published into the item list with size 0 and craftable=true
     * (CraftingGridCache.java:269-294 - setPatternsFromCraftingMethods copies each output and calls setCraftable(true),
     * published through CraftingGridCache.java:423-433 -> IItemList.addCrafting, ItemList.java:122-139), and AE2's own
     * terminal filters its craftable view on exactly that flag (ItemRepo.java:247 {@code is.isCraftable()}).
     * A copy keeps it (AEItemStack.java:44-51, {@code setCraftable(is.isCraftable())} at :47), which is why the
     * {@code stack.copy()} in {@link #refresh()} does not lose the answer.
     * {@link ICraftingGrid#canEmitFor(IAEItemStack)} is only the fallback: its set is filled by
     * ICraftingGrid.setEmitable, whose only caller is a level emitter with a crafting card watching an item
     * (PartLevelEmitter.java:734-742), and the API describes it as "can be requested via a crafting emitter"
     * (ICraftingGrid.java:106-110, implementation CraftingGridCache.java:590-591). It is therefore false for almost
     * every craftable item - which is what made every middle click report a missing pattern.
     */
    private static boolean craftable(IAEItemStack stack, ICraftingGrid craftGrid) {
        if (stack == null) return false;
        if (stack.isCraftable()) return true;
        return craftGrid != null && craftGrid.canEmitFor(normalized(stack));
    }

    /**
     * Copy of a view stack with the count written to one, for the "which item, not how many" contract of canEmitFor.
     * The view stack itself is never touched, so the snapshot keeps showing the real amount. Note that equality here is
     * definition only - AEItemStack.hashCode is the definition hash (AEItemStack.java:426-428) and equals compares
     * definitions (AEItemStack.java:431-433) - so the count was never the reason a lookup failed; this copy states the
     * intent instead of relying on that.
     */
    private static IAEItemStack normalized(IAEItemStack stack) {
        IAEItemStack copy = stack.copy();
        copy.setStackSize(1);
        return copy;
    }

    /**
     * Diagnoses a craft request against the live grid, in the order the hints are read: a dead node means the network
     * is offline, a missing CRAFT permission is a permission problem and must not be reported as a missing pattern,
     * an absent crafting cache means the grid has not published its patterns yet, and only the last case is "no pattern
     * produces this item". Returns null when the order may start.
     */
    private String craftDenial(IAEItemStack stack) {
        IGridNode node = node();
        if (node == null || !node.isActive() || node.getGrid() == null) return CRAFT_HINTS[CRAFT_OFFLINE];
        if (!permission(SecurityPermissions.CRAFT)) return CRAFT_HINTS[CRAFT_NO_PERMISSION];
        ICraftingGrid craftGrid = node.getGrid().getCache(ICraftingGrid.class);
        if (craftGrid == null) return CRAFT_HINTS[CRAFT_NO_GRID];
        return craftable(stack, craftGrid) ? null : CRAFT_HINTS[CRAFT_NO_PATTERN];
    }

    /**
     * Every reason a craft request is refused now lands in the confirm panel's alert strip instead of the chat: the
     * order flow produces it, so it belongs to the panel that is about to open (or that stayed open). The chat keeps
     * only failures that escape the order itself.
     */
    private void craftHint(String key) {
        notice(NOTICE_WARN, key == null ? CRAFT_HINTS[CRAFT_NO_PATTERN] : key);
    }

    /**
     * Step one: the amount panel posted a stack size for the visible storage cell. An item no pattern can produce is
     * reported instead of opening anything, which also keeps the order from leaving a job behind for an item that can
     * never be crafted. The criterion is AE2's own storage flag ({@link #craftable}), and a refusal says why: offline,
     * no CRAFT permission, no published pattern cache, or no pattern for this item.
     */
    private void beginCraft(int index, String text, boolean autoStart, boolean follow) {
        if (pendingCraft != null || pendingConfirm != null) return;
        if (index < 0 || index >= itemView.size()) return;
        String denial = craftDenial(itemView.get(index));
        if (denial != null) {
            craftHint(denial);
            return;
        }
        IGridNode node = node();
        ICraftingGrid craftingGrid = node.getGrid().getCache(ICraftingGrid.class);
        IAEItemStack request = itemView.get(index).copy();
        request.setStackSize(craftAmount(text));
        pendingGrid = node.getGrid();
        // P2-F: the order takes the one panel over. Asked after the denial check above, so an order this network
        // refuses leaves the status face the player was reading exactly as it was.
        statusView = false;
        pendingConfirm = new CraftConfirm(request, autoStart, follow);
        pendingCraft = craftingGrid.beginCraftingJob(player.worldObj, pendingGrid,
                new PlayerSource(player, host.actionHost()), request, null);
    }

    /**
     * Step three: submit on the picked CPU. The index addresses the list the confirm snapshot was built from
     * (CraftConfirm.cpus), so a stale click is resolved against the list it was drawn from and then re-checked against
     * the live CPU before anything is sent: the CPU repeats those conditions on arrival anyway
     * (CraftingCPUCluster.java:1019-1021), which is why a rejected submit reports back instead of silently vanishing.
     */
    private void submitCraft(int index) {
        CraftConfirm confirm = pendingConfirm;
        if (confirm == null || confirm.job == null || !permission(SecurityPermissions.CRAFT)) return;
        IGridNode node = node();
        IGrid grid = node == null ? null : node.getGrid();
        ICraftingGrid craftingGrid = grid == null ? null : grid.getCache(ICraftingGrid.class);
        if (craftingGrid == null || grid != confirm.grid) { discardCraft(); return; }
        // -1 is the automatic choice; anything above the shipped list is stale and is ignored rather than guessed.
        if (index >= confirm.cpus.size()) return;
        ICraftingCPU cpu = index >= 0 ? confirm.cpus.get(index) : null;
        if (cpu != null && !confirm.selectable(cpu)) {
            // The panel stays open; the snapshot that follows this action carries the refreshed CPU table.
            notice(NOTICE_WARN, cpu.isBusy() ? "pe.ae.cpu_busy" : "pe.ae.cpu_no_space");
            return;
        }
        ICraftingLink link = craftingGrid.submitJob(confirm.job, null, cpu, true,
                new PlayerSource(player, host.actionHost()));
        if (link == null) {
            notice(NOTICE_ERROR, "pe.ae.craft_failed");
            discardCraft();
            return;
        }
        String name = cpu == null || cpu.getName() == null || cpu.getName().isEmpty()
                ? StatCollector.translateToLocal("pe.ae.cpu_auto") : cpu.getName();
        notice(NOTICE_INFO, "pe.ae.craft_submitted", name);
        pendingConfirm = null;
    }

    /** Cancels the request, drops the finished job and forgets the order; safe to call with nothing pending. */
    private void discardCraft() {
        if (pendingCraft != null) { pendingCraft.cancel(true); pendingCraft = null; }
        pendingGrid = null;
        pendingConfirm = null;
        plan = null;
    }

    /** One line of the alert strip: severity, the lang key and its arguments, and when it was queued. */
    private static final class Notice {
        final int level;
        final String key;
        final String[] args;
        final long stamp;
        Notice(int level, String key, String[] args, long stamp) {
            this.level = level; this.key = key; this.args = args; this.stamp = stamp;
        }
    }

    /**
     * Panel notices outlive the container on purpose: the confirm panel is closed by the same click that submits,
     * cancels or expires an order, so a queue owned by the container would be lost exactly when the player wants to
     * read it. This map is keyed by the player UUID - not the name, which two saves can share - capped at
     * {@link #NOTICE_MAX} rows, pruned by {@link #NOTICE_TTL} on every snapshot and dropped when the player logs out or
     * the save unloads ({@link NoticeCleanup}), so a closed panel, a reopened terminal and a new session all show the
     * same recent rows while nothing survives the player it belonged to. It is server side only (the client renders
     * from its snapshot) and only touched from the server thread, which is why a plain HashMap is enough. The NC
     * warnings of a future non consumable pattern feature belong in this same queue.
     */
    private static final Map<String, List<Notice>> NOTICES = new HashMap<>();
    /** Set by the first notice: a queue no player ever filled needs no listener. */
    private static boolean noticeCleanupRegistered;

    /**
     * Clears the queue of one player when they leave, and every queue when the save unloads. Registered on both buses
     * from {@link #notice}, because the mod's own event registration (PECore) is not part of this change.
     */
    public static final class NoticeCleanup {
        @SubscribeEvent public void playerLoggedOut(PlayerLoggedOutEvent event) {
            if (event.player != null) NOTICES.remove(event.player.getUniqueID().toString());
        }
        /** The overworld going away is the server stopping, which is when every queue becomes stale. */
        @SubscribeEvent public void worldUnloaded(WorldEvent.Unload event) {
            if (event.world != null && !event.world.isRemote && event.world.provider.dimensionId == 0) NOTICES.clear();
        }
    }

    /** Server thread only, like the map itself; the flag keeps the two registrations to one. */
    private static void registerNoticeCleanup() {
        if (noticeCleanupRegistered) return;
        noticeCleanupRegistered = true;
        FMLCommonHandler.instance().bus().register(new NoticeCleanup());
        MinecraftForge.EVENT_BUS.register(new NoticeCleanup());
    }

    /**
     * W59 / P1-5: the cross dimension interruption. The per tick check cannot be relied on for this cause: the vanilla
     * respawn packet makes the client drop the window, and the close packet can reach the server before the container
     * ticks again, so the dimension a session started in is never named. This event is the one place that runs while
     * the session still exists, and it locates the session through the store's own session registry - not through the
     * player's openContainer, which is exactly the thing that may already be gone.
     */
    public static final class DimensionGuard {
        @SubscribeEvent public void changed(PlayerChangedDimensionEvent event) {
            if (event.player == null) return;
            TerminalInventoryStore store = TerminalInventoryStore.get(event.player.worldObj);
            TerminalContainer session = store == null ? null : store.sessionOf(event.player);
            if (session != null) session.dimensionInterrupted();
        }
    }

    /** Server thread only; the flag keeps the two registrations to one, and both buses carry this event. */
    private static boolean dimensionGuardRegistered;

    private static void registerDimensionGuard() {
        if (dimensionGuardRegistered) return;
        dimensionGuardRegistered = true;
        FMLCommonHandler.instance().bus().register(new DimensionGuard());
        MinecraftForge.EVENT_BUS.register(new DimensionGuard());
    }

    /** Queue one panel notice; the oldest row is dropped once the ring is full. */
    private void notice(int level, String key, Object... args) {
        if (player.worldObj.isRemote) return;
        registerNoticeCleanup();
        String[] values = new String[args.length];
        for (int i = 0; i < args.length; i++) values[i] = String.valueOf(args[i]);
        String owner = player.getUniqueID().toString();
        List<Notice> queue = NOTICES.get(owner);
        if (queue == null) { queue = new ArrayList<>(); NOTICES.put(owner, queue); }
        queue.add(new Notice(level, key, values, System.currentTimeMillis()));
        while (queue.size() > NOTICE_MAX) queue.remove(0);
    }

    /**
     * The alert strip as it travels: newest first, so the client draws row 0 without reversing anything. Only the lang
     * key and the stringified arguments are shipped - the server locale is not the player's, so the client formats.
     */
    private NBTTagList noticesTag() {
        NBTTagList rows = new NBTTagList();
        if (player.worldObj.isRemote) return rows;
        List<Notice> queue = NOTICES.get(player.getUniqueID().toString());
        if (queue == null) return rows;
        long now = System.currentTimeMillis();
        for (Iterator<Notice> iterator = queue.iterator(); iterator.hasNext();)
            if (now - iterator.next().stamp > NOTICE_TTL) iterator.remove();
        for (int i = queue.size() - 1; i >= 0; i--) {
            Notice notice = queue.get(i);
            NBTTagCompound value = new NBTTagCompound();
            value.setInteger("lvl", notice.level);
            value.setString("key", notice.key);
            NBTTagList args = new NBTTagList();
            for (String arg : notice.args) args.appendTag(new NBTTagString(arg));
            value.setTag("args", args);
            value.setLong("stamp", notice.stamp);
            rows.appendTag(value);
        }
        return rows;
    }

    /**
     * W31 feature 2 data: what the open order is short of right now.
     *
     * <p>The arithmetic is AE2's (ContainerCraftConfirm:169-198): take the amount the plan wants to pull out of storage
     * and ask the network, in SIMULATE mode, how much of it it can actually hand over. The demand comes from the plan
     * entries with a positive stack size - those are the tree leaves, the raw material this order has to take out of the
     * network. Entries that only carry a count requestable are the items the CPUs craft, not material; counting them
     * would report the order's own product as missing and light the button on every single order.</p>
     *
     * <p>Deliberate difference to AE2: its confirm screen only ships a missing list for a <em>simulation</em> job
     * (ContainerCraftConfirm:167), and this terminal refuses simulation jobs ({@link #resolveCraft}), so keying the list
     * on the job's beginning snapshot would leave it permanently empty and the button would never appear. It is measured
     * against the live storage grid instead, from the cached plan split, on every snapshot while the panel is open, so
     * draining the network while the panel waits is reflected within the 10 tick snapshot beat
     * (detectAndSendChanges:331).</p>
     */
    private Missing missingOf(PlanIndex index) {
        Missing missing = new Missing();
        if (index == null) return missing;
        IStorageGrid storage = storage();
        if (storage == null || storage.getItemInventory() == null) return missing;
        // A player who cannot extract sees an empty storage grid in the first place, so the panel is unreachable for
        // them; the guard keeps the list from claiming "everything is missing" if that ever changes.
        if (!permission(SecurityPermissions.EXTRACT)) return missing;
        PlayerSource source = new PlayerSource(player, host.actionHost());
        for (IAEItemStack planned : index.stored) {
            long demand = planned.getStackSize();
            if (demand <= 0) continue;
            IAEItemStack request = planned.copy();
            request.reset();
            request.setStackSize(demand);
            IAEItemStack answered = storage.getItemInventory().extractItems(request, Actionable.SIMULATE, source);
            long shortfall = demand - (answered == null ? 0 : answered.getStackSize());
            if (shortfall <= 0) continue;
            missing.kinds++;
            missing.total += shortfall;
            // Only the bookmark rows are materialised: a thousand entry plan would otherwise allocate a thousand
            // stacks on every snapshot to ship thirty two of them.
            if (missing.rows.size() >= MISSING_CAP) continue;
            request.setStackSize(shortfall);
            missing.rows.add(request);
        }
        return missing;
    }

    /** What the open order is short of: the bookmark rows, and the honest kind and piece counts for the header. */
    private static final class Missing {
        final List<IAEItemStack> rows = new ArrayList<>();
        int kinds;
        long total;
    }

    /** One populated plan, split the way the confirm panel draws it, with the real totals AE2's plan reports. */
    private static final class PlanIndex {
        final ICraftingJob job;
        /** What the CPUs have to produce: plan entries with a positive requestable count. */
        final List<IAEItemStack> craft = new ArrayList<>();
        /** What the network has to hand over: plan entries with a positive stored amount, the tree leaves. */
        final List<IAEItemStack> stored = new ArrayList<>();
        int craftTotal, storedTotal;
        PlanIndex(ICraftingJob job) { this.job = job; }
    }

    /**
     * The plan of the open order, walked once per job. {@link ICraftingJob#populatePlan} rebuilds the whole crafting
     * tree, so doing it on every snapshot ({@link #detectAndSendChanges} sends one every 10 ticks) was the last O(tree)
     * job left in the tick; it now happens when the job becomes ready and the panel pages through the cached split.
     * The split is AE2's own (ContainerCraftConfirm:176-222): a positive requestable count is an item the CPUs craft, a
     * positive stored amount is material the network gives - which is also why the missing list reads the second half.
     * Both sides are capped at {@link #PLAN_CAP} entries so one absurd order cannot pin megabytes in memory.
     */
    private PlanIndex planIndex(CraftConfirm confirm) {
        if (confirm == null || confirm.job == null) return null;
        if (plan != null && plan.job == confirm.job) return plan;
        plan = null;
        IItemList<IAEItemStack> walked = AEApi.instance().storage().createItemList();
        try {
            confirm.job.populatePlan(walked);
        } catch (RuntimeException ignored) {
            // A plan walk must never escape into the server tick (the same guard CraftConfirm.planTag applies).
            return null;
        }
        PlanIndex index = new PlanIndex(confirm.job);
        for (IAEItemStack planned : walked) {
            long requestable = planned.getCountRequestable();
            if (requestable > 0) {
                index.craftTotal++;
                if (index.craft.size() < PLAN_CAP) index.craft.add(planAmount(planned, requestable));
            }
            long available = planned.getStackSize();
            if (available > 0) {
                index.storedTotal++;
                if (index.stored.size() < PLAN_CAP) index.stored.add(planAmount(planned, available));
            }
        }
        plan = index;
        craftPage = 0;
        storedPage = 0;
        return index;
    }

    private static IAEItemStack planAmount(IAEItemStack stack, long amount) {
        IAEItemStack copy = stack.copy();
        copy.setStackSize(amount);
        return copy;
    }

    /** Paging action of the confirm panel; the last page is applied by {@link #pagesTag} where the sizes are known. */
    private void pagePlan(boolean craftBlock, int step) {
        if (craftBlock) craftPage = Math.max(0, craftPage + Integer.signum(step));
        else storedPage = Math.max(0, storedPage + Integer.signum(step));
    }

    /**
     * The visible page of both plan blocks plus their paging header, so the client can draw "3/17" and light the
     * arrows without ever holding the plan: 16 entries per block per snapshot instead of the whole order.
     */
    private NBTTagCompound pagesTag(PlanIndex index) {
        int craftPages = pages(index == null ? 0 : index.craft.size());
        int storedPages = pages(index == null ? 0 : index.stored.size());
        craftPage = Math.max(0, Math.min(craftPage, craftPages - 1));
        storedPage = Math.max(0, Math.min(storedPage, storedPages - 1));
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("craftPage", craftPage); tag.setInteger("craftPages", craftPages);
        tag.setInteger("craftTotal", index == null ? 0 : index.craftTotal);
        tag.setInteger("storedPage", storedPage); tag.setInteger("storedPages", storedPages);
        tag.setInteger("storedTotal", index == null ? 0 : index.storedTotal);
        tag.setTag("craft", pageTag(index == null ? null : index.craft, craftPage * PLAN_PAGE_SIZE));
        tag.setTag("stored", pageTag(index == null ? null : index.stored, storedPage * PLAN_PAGE_SIZE));
        return tag;
    }

    private static int pages(int size) { return Math.max(1, (size + PLAN_PAGE_SIZE - 1) / PLAN_PAGE_SIZE); }

    private static NBTTagList pageTag(List<IAEItemStack> list, int from) {
        NBTTagList rows = new NBTTagList();
        if (list == null) return rows;
        for (int i = from; i < Math.min(list.size(), from + PLAN_PAGE_SIZE); i++) {
            NBTTagCompound value = new NBTTagCompound();
            list.get(i).writeToNBT(value);
            rows.appendTag(value);
        }
        return rows;
    }

    /**
     * P2-F: the status face of the panel - what every CPU of this network is doing right now.
     *
     * <p>Every field is AE2's own answer and none of them is derived here by guesswork:
     * {@link ICraftingCPU#isBusy()} decides "has a job", {@link ICraftingCPU#getFinalOutput()} is the job's output
     * stack (the icon and the name), {@link ICraftingCPU#getRemainingItemCount()}/{@code getStartItemCount()} are the
     * crafting steps left and planned (CraftingCPUCluster:1677-1690, counted in items of the tree that still have to be
     * pushed through), and the percentage is computed here rather than on the client so the client only ever prints
     * the server's number. {@code getElapsedTime()} is deliberately not shipped: it is a wall clock measure kept in
     * nanoseconds (CraftingCPUCluster:1670-1680), it would change on every snapshot and the panel has no room for it.</p>
     *
     * <p>Two counts ride beside the rows: {@code cpuTotal} and {@code busy} cover the whole network even when the row
     * list is capped, so the header can say "24 of 200" without shipping 200 rows. The cap is
     * {@link #CPU_BUDGET_ROWS} - the same number the confirm face's CPU table is trimmed to - which keeps the new face
     * inside the same budget instead of measuring (and gzipping) an arbitrarily long list five times per snapshot.
     * The rows are ordered by {@link CraftConfirm#ORDER}, the order the confirm face lists the same CPUs in, so a
     * player switching faces sees the same machine at the same position.</p>
     *
     * <p>A player without the CRAFT permission gets the counts but no rows ({@code denied}): the CPU list of a network
     * is what the confirm face already withholds from them, and inventing a second answer here would be a leak.</p>
     */
    private NBTTagCompound statusTag(ICraftingGrid craftingGrid, boolean mayCraft) {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setBoolean("denied", !mayCraft);
        if (craftingGrid == null) return tag;
        List<ICraftingCPU> cpus = new ArrayList<>();
        for (ICraftingCPU cpu : craftingGrid.getCpus()) cpus.add(cpu);
        Collections.sort(cpus, CraftConfirm.ORDER);
        int busy = 0;
        for (ICraftingCPU cpu : cpus) if (cpu.isBusy()) busy++;
        tag.setInteger("cpuTotal", cpus.size());
        tag.setInteger("busy", busy);
        if (!mayCraft) return tag;
        NBTTagList rows = new NBTTagList();
        for (int i = 0; i < cpus.size() && i < CPU_BUDGET_ROWS; i++) {
            ICraftingCPU cpu = cpus.get(i);
            NBTTagCompound row = new NBTTagCompound();
            String name = cpu.getName();
            row.setString("name", name == null ? "" : name);
            row.setBoolean("busy", cpu.isBusy());
            // Both counters are 0 on an idle CPU (CraftingCPUCluster:535-540 resets them when a job ends), so an idle
            // row needs no job and no arithmetic on the client.
            long total = cpu.getStartItemCount(), remain = cpu.getRemainingItemCount();
            row.setLong("total", total);
            row.setLong("remain", remain);
            row.setInteger("pct", progress(total, remain));
            // Only a running job has an output to name. getFinalOutput keeps answering after a job ends
            // (CraftingCPUCluster:233-236 returns a field that is only cleared by resetFinalOutput), so shipping it
            // unconditionally would let an idle row be drawn with a job it already finished - and it would be the most
            // expensive field of the row doing that.
            IAEItemStack output = cpu.isBusy() ? cpu.getFinalOutput() : null;
            if (output != null) {
                NBTTagCompound out = new NBTTagCompound();
                output.writeToNBT(out);
                row.setTag("out", out);
            }
            rows.appendTag(row);
        }
        tag.setTag("cpus", rows);
        return tag;
    }

    /** Steps done in percent, clamped; the one place progress is computed, so no client has to hold the formula. */
    private static int progress(long total, long remain) {
        if (total <= 0) return 0;
        long done = Math.max(0, Math.min(total, total - remain));
        // Double, not long arithmetic: "done * 100" would overflow for a job near Long.MAX_VALUE.
        return (int) Math.max(0, Math.min(100, Math.round(done * 100.0 / total)));
    }

    /** Bookmark payload of the alert strip; the true counts travel beside it as plain integers. */
    private static NBTTagList missingTag(List<IAEItemStack> rows) {
        NBTTagList tag = new NBTTagList();
        for (IAEItemStack stack : rows) {
            NBTTagCompound value = new NBTTagCompound();
            stack.writeToNBT(value);
            tag.appendTag(value);
        }
        return tag;
    }

    /**
     * W31 feature 3: AE2's "optimize patterns" bit shift, applied to the pattern slots of this network.
     *
     * <p>Semantics are AE2's (ContainerOptimizePatterns:93-96 + :125-168): a planned item is only touched when exactly
     * one pattern of the network produces it and that pattern is not a work bench pattern; the shift itself is
     * {@link PatternMultiplierHelper#applyModification}, which doubles (or halves) the "Count"/"Cnt" of every entry and
     * therefore the whole input and output side of that pattern. Nothing is merged and no matching rule changes.</p>
     *
     * <p>The network needs a pattern optimization matrix, the same precondition AE2 checks before it lets the panel run
     * (ContainerCraftConfirm:137-139). Without it the player gets the hint instead of a silent no-op.</p>
     *
     * <p>That tile is a channeled device (TilePatternOptimizationMatrix:9 sets GridFlags.REQUIRE_CHANNEL), but losing
     * power or a channel does not take a node out of its machine set: GridNode only calls {@code myGrid.remove} when the
     * node moves to another grid or is destroyed (GridNode:229-233, :261-264). So the test below really answers "is a
     * matrix connected to this network", and an unpowered but connected one still counts - exactly like AE2.</p>
     */
    private void optimizePatterns() {
        if (!permission(SecurityPermissions.BUILD)) return;
        CraftConfirm confirm = pendingConfirm;
        IGridNode node = node();
        IGrid grid = node == null ? null : node.getGrid();
        if (confirm == null || confirm.job == null || confirm.state != CraftConfirm.STATE_CONFIRM
                || grid == null || grid != confirm.grid) {
            craftHint("pe.ae.optimize_none");
            return;
        }
        if (grid.getMachines(TilePatternOptimizationMatrix.class).isEmpty()) {
            craftHint("pe.ae.optimize_need_matrix");
            return;
        }
        List<PatternSlot> slots = patternSlots(grid);
        IItemList<IAEItemStack> plan = AEApi.instance().storage().createItemList();
        try {
            confirm.job.populatePlan(plan);
        } catch (RuntimeException ignored) {
            craftHint("pe.ae.optimize_none");
            return;
        }
        for (IAEItemStack planned : plan) {
            long requestable = planned.getCountRequestable();
            if (requestable <= 0) continue;
            PatternSlot only = null;
            int matches = 0;
            for (PatternSlot slot : slots) {
                if (!slot.produces(planned)) continue;
                matches++;
                only = slot;
                if (matches > 1) break;
            }
            // "Exactly one pattern produces it" and "not a work bench pattern": both filters are AE2's own
            // (ContainerOptimizePatterns:95-96, ICraftingPatternDetails.isCraftable:44-46).
            if (matches != 1 || only.details.isCraftable()) continue;
            long perCraft = only.amountOf(planned);
            if (perCraft <= 0 || !only.shiftable()) continue;
            // The plan says how much of the item the order produces, not how often the pattern runs: this build only
            // fills countRequestable (CraftingTreeProcess.getPlan:263-268, CraftingTreeNode.getPlan:326-346), so the
            // crafts figure is derived here.
            long crafts = (requestable + perCraft - 1) / perCraft;
            // One craft is the target (maximumCrafts 1), and the pattern's own bit budget caps it: a longer shift would
            // overflow an entry (PatternMultiplierHelper:12-39).
            int bits = Math.min(ContainerOptimizePatterns.getBitMultiplier(crafts, perCraft, 1),
                    PatternMultiplierHelper.getMaxBitMultiplier(only.details));
            if (bits > only.bits) only.bits = bits;
        }
        int chosen = 0;
        for (PatternSlot slot : slots) if (slot.bits > 0) chosen++;
        if (chosen == 0) {
            craftHint("pe.ae.optimize_none");
            return;
        }
        // AE2 pauses the crafting grid rebuild around the whole batch (ContainerOptimizePatterns:141-176) so one edit
        // does not rebuild the pattern cache once per slot.
        CraftingGridCache.pauseRebuilds();
        try {
            for (PatternSlot slot : slots) {
                if (slot.bits <= 0) continue;
                ItemStack modified = slot.stack.copy();
                PatternMultiplierHelper.applyModification(modified, slot.bits);
                slot.inventory.setInventorySlotContents(slot.slot, modified);
            }
        } finally {
            CraftingGridCache.unpauseRebuilds();
        }
        notice(NOTICE_INFO, "pe.ae.optimize_done", chosen);
    }

    /**
     * Every pattern slot this network can hand to the optimizer: one entry per slot of every interface class AE2 knows
     * about - its own three plus the ones {@code AEContent.registerInterfaceClasses} added in postInit - skipping hosts
     * that do not allow optimization and slots that are empty or hold something other than a pattern. The inventory is
     * asked for its size instead of assuming 36, because the paged tiers change it.
     */
    private List<PatternSlot> patternSlots(IGrid grid) {
        List<PatternSlot> slots = new ArrayList<>();
        InterfaceTerminalRegistry registry = InterfaceTerminalRegistry.instance();
        if (registry == null) return slots;
        for (Class<? extends IInterfaceViewable> type : registry.getSupportedClasses()) {
            for (IGridNode machineNode : grid.getMachines(type)) {
                if (!(machineNode.getMachine() instanceof IInterfaceViewable)) continue;
                IInterfaceViewable machine = (IInterfaceViewable) machineNode.getMachine();
                if (!machine.allowsPatternOptimization()) continue;
                IInventory patterns = machine.getPatterns();
                if (patterns == null) continue;
                for (int i = 0; i < patterns.getSizeInventory(); i++) {
                    ItemStack stack = patterns.getStackInSlot(i);
                    // An encoded pattern always carries its tag, and PatternMultiplierHelper reads it without a null
                    // check (PatternMultiplierHelper:68-75), so an untagged stack is not a candidate.
                    if (stack == null || !stack.hasTagCompound()
                            || !(stack.getItem() instanceof ICraftingPatternItem)) continue;
                    ICraftingPatternDetails details = ((ICraftingPatternItem) stack.getItem())
                            .getPatternForItem(stack, player.worldObj);
                    if (details != null) slots.add(new PatternSlot(patterns, i, copy(stack), details));
                }
            }
        }
        return slots;
    }

    /**
     * False when any entry of the pattern carries no amount. Both bit counters of PatternMultiplierHelper walk the zero
     * bits of every entry (PatternMultiplierHelper:14-39, :41-66) and would never terminate on a zero sized one, so a
     * pattern that fails this test is not a candidate for a shift at all - neither for the optimizer nor for the
     * per interface multiply of W43.
     */
    private static boolean shiftable(ICraftingPatternDetails details) {
        for (IAEItemStack input : details.getInputs()) if (input != null && input.getStackSize() <= 0) return false;
        for (IAEItemStack output : details.getOutputs()) if (output != null && output.getStackSize() <= 0) return false;
        return true;
    }

    /** One pattern slot of one interface, carrying the bit shift computed for it (0 = untouched). */
    private static final class PatternSlot {
        private final IInventory inventory;
        private final int slot;
        private final ItemStack stack;
        private final ICraftingPatternDetails details;
        private int bits;

        private PatternSlot(IInventory inventory, int slot, ItemStack stack, ICraftingPatternDetails details) {
            this.inventory = inventory;
            this.slot = slot;
            this.stack = stack;
            this.details = details;
        }

        /** True when this pattern produces the item, asked on the condensed outputs (one entry per output item). */
        private boolean produces(IAEItemStack stack) {
            for (IAEItemStack output : details.getCondensedOutputs())
                if (output != null && output.isSameType(stack)) return true;
            return false;
        }

        /** The same test the per interface multiply uses, so both share one definition of "has amounts". */
        private boolean shiftable() {
            return TerminalContainer.shiftable(details);
        }

        /** Amount of that item one craft of this pattern yields. */
        private long amountOf(IAEItemStack stack) {
            for (IAEItemStack output : details.getCondensedOutputs())
                if (output != null && output.isSameType(stack)) return output.getStackSize();
            return 0;
        }
    }

    /** Slot 9 holds an item that is not a blank pattern, so nothing may be put there. */
    private static final int BLANK_BLOCKED = -1;
    /** Slot 9 already sits at its cap: nothing is missing and nothing has to be reported. */
    private static final int BLANK_FULL = -2;

    /**
     * Tops the blank pattern slot up from the network, the way AE2's own pattern terminals do it
     * (ContainerMEMonitorable:442-460): only the missing amount is requested and the slot is never replaced.
     * One code path serves both callers - the manual button (fill up to the cap and report, {@link #refillBlanks})
     * and the silent refill after an encode (exactly the single pattern the encode consumed, {@link #encode}).
     * Returns how many blank patterns were moved, or {@link #BLANK_BLOCKED} / {@link #BLANK_FULL}; 0 means the
     * network answered with nothing, which the automatic caller swallows on purpose.
     */
    private int fillBlanks(int wanted) {
        // Same permission as the manual button: this only reads blanks out of the network into an already open editor.
        if (wanted <= 0 || !fillable()) return 0;
        IStorageGrid storage = storage();
        if (storage == null) return 0;
        ItemStack required = AEApi.instance().definitions().materials().blankPattern().maybeStack(1).orNull();
        if (required == null) return 0;
        ItemStack blank = persistent.getStackInSlot(PATTERN_BLANK);
        if (blank != null && (blank.getItem() != required.getItem() || blank.getItemDamage() != required.getItemDamage()))
            return BLANK_BLOCKED;
        // A group follows the item's runtime limit, including InfiniStack's enlarged stacks.
        int room = required.getMaxStackSize() - (blank == null ? 0 : blank.stackSize);
        if (room <= 0) return BLANK_FULL;
        int move = Math.min(wanted, room);
        IAEItemStack request = AEItemStack.create(required);
        request.setStackSize(move);
        IAEItemStack extracted = storage.getItemInventory()
                .extractItems(request, Actionable.MODULATE, new PlayerSource(player, host.actionHost()));
        if (extracted == null || extracted.getStackSize() <= 0) return 0;
        int moved = (int) Math.min(Integer.MAX_VALUE, extracted.getStackSize());
        ItemStack filled = extracted.getItemStack();
        filled.stackSize = moved;
        if (blank == null) {
            persistent.setInventorySlotContents(PATTERN_BLANK, filled);
        } else {
            // Merged and written once: replacing the slot with the extracted stack would drop the blanks already there.
            ItemStack merged = blank.copy();
            merged.stackSize = blank.stackSize + moved;
            persistent.setInventorySlotContents(PATTERN_BLANK, merged);
        }
        return moved;
    }

    /** The manual button: fill slot 9 up to the cap and say what happened. */
    private void refillBlanks() {
        if (!fillable()) return;
        int moved = fillBlanks(Integer.MAX_VALUE);
        if (moved == BLANK_BLOCKED) player.addChatMessage(new ChatComponentTranslation("pe.ae.blank_blocked"));
        else if (moved == BLANK_FULL) return;
        else if (moved == 0) player.addChatMessage(new ChatComponentTranslation("pe.ae.blank_missing"));
        else player.addChatMessage(new ChatComponentTranslation("pe.ae.blank_refilled", moved));
    }

    /** NEI crafting recipe: the grid is cleared first so no leftover ingredient can slip into the encoded pattern. */
    private void fillCrafting(String text) {
        if (!fillable()) return;
        // 编码态：这块 3x3 此刻不是在合成，而是在给样板终端写输入 —— 回落到那一路。配方被写成 ghost 进编码区，
        // 既不查也不产生真物品，于是"没有也能编样板"这件事仍然成立，而合成矩阵一格都不动。
        if (setting(SW_CRAFT_MODE) != 0) {
            fillInputs(text);
            return;
        }
        // 合成态：格子里的东西就是玩家的真物品，所以这里只允许"清空 + 向网络要料"。
        //
        // <p><b>绝不能再凭空写入。</b>原实现是
        // {@code crafting.setInventorySlotContents(i, single(grid.get(i)))} —— 把配方物品直接塞进真实合成矩阵，
        // 全程不查 storage、不查背包、不查 {@code EXTRACT} 权限（{@code fillable()} 只要 BUILD 或 CRAFT，
        // :1929-1931）。而 {@code onCraftMatrixChanged} 会立刻算产物并 {@code persist()}（:1074-1078），
        // 那 9 格是 crafting mirrors（:228、:1110 的 dropRealSlots 会把它们当真实物品交给玩家）——
        // 于是 NEI 的快速补全可以凭空造出任何阶段的东西并落盘。{@link #pullRecipe} 是唯一一条会向
        // {@code storage} 要料的路径（{@code handOver} 里 SIMULATE 之后才 MODULATE，:3290-3302），
        // 取不到就留空并注册 {@code pendingFill} 重试，所以把它接在后面就是全部校验。</p>
        List<ItemStack> grid = decodeStacks(text);
        if (grid == null || grid.size() != CRAFTING_GRID) return;
        // P2-E: this path replaces the whole manual grid, so a pending pull registration can no longer describe it.
        clearPending();
        pushUndo();
        // 先清再取：替换语义（第二次补全顶掉第一次）与"只填空格"的取料逻辑因此可以共存。
        for (int i = 0; i < CRAFTING_GRID; i++) crafting.setInventorySlotContents(i, null);
        onCraftMatrixChanged(crafting);
        pullRecipe(text);
    }

    /**
     * NEI processing recipe transfer, replacement semantics. The first input page is emptied before the recipe is
     * written into it, so a second transfer replaces the first one instead of appending to it: the old loop skipped
     * every occupied cell (it scanned forward with {@code getStackInSlot(...) != null}) and therefore spread four
     * consecutive transfers of four different recipes over one page, which reads as one pile of overlapping ghosts.
     * Recipe order is kept, cells that do not fit on the page are counted instead of silently dropped, and later pages
     * stay untouched because they are the place a hand-built extension lives.
     * <p>
     * W58: the payload also carries the recipe's not-consumed (NC) inputs, which arrive as a count of 0
     * (:isNotConsumed); they are no longer dropped. They go into the NC region (:NC_START) and never into the input
     * page, so a consumed entry lands on exactly the cell it landed on before W58 - an NC entry used to take no cell at
     * all - and the two regions stay separable for the player, who then picks the plain or the NC encode button
     * himself instead of getting one of the two by accident. Both regions are cleared first: the transfer replaces the
     * recipe, it does not merge with the previous one. The NC row has NC_SIZE cells; what does not fit is reported, not
     * swallowed.
     */
    /**
     * NEI processing recipe transfer, replacement semantics - over the <b>whole</b> input region, not just the page in
     * view.
     *
     * <p>This used to transfer into page 0 and drop everything past its 64 cells. Two things followed from that: a
     * recipe page wider than one page (a GregTech large-machine page can list more kinds than that) produced a pattern
     * with its tail missing, and the other three pages kept whatever an earlier transfer had left behind - which
     * {@link #encode} reads as ingredients of the new recipe because it walks all {@link #INPUT_SIZE} cells. A transfer
     * now clears every page and writes from the first cell of the region, so what the editor holds after it is exactly
     * the recipe; what does not fit in 256 cells is reported, not swallowed.</p>
     */
    private void fillInputs(String text) {
        if (!fillable()) return;
        List<ItemStack> stacks = decodeStacks(text, NEI_PAYLOAD_MAX);
        if (stacks == null) return;
        if (setting(SW_MERGE) != 0) stacks = merged(stacks);
        inputPage = 0;
        pushUndo();
        clearRegion(INPUT_START, INPUT_SIZE);
        clearRegion(NC_START, NC_SIZE);
        int cell = 0, total = 0, ncTotal = 0, ncPlaced = 0;
        for (ItemStack stack : stacks) {
            if (stack == null) continue;
            total++;
            if (isNotConsumed(stack)) {
                ncTotal++;
                if (ncPlaced < NC_SIZE)
                    persistent.setInventorySlotContents(NC_START + ncPlaced++, ghostStack(stack, 1));
                continue;
            }
            if (cell >= INPUT_SIZE) continue;
            persistent.setInventorySlotContents(INPUT_START + cell, encoderGhost(stack));
            cell++;
        }
        if (cell < total - ncTotal) player.addChatMessage(
                new ChatComponentTranslation("pe.ae.nei_truncated", cell, total - ncTotal));
        // P3-2: this was the dead key the audit found - the transfer reported the placed and the dropped counts
        // separately and nobody ever said how many the recipe brought in. One line names the total (which is what the
        // player has to reconcile against the recipe page) and the dropped line below still reports the overflow.
        if (ncTotal > 0) player.addChatMessage(new ChatComponentTranslation("pe.ae.nei_nc", ncTotal));
        if (ncTotal > ncPlaced) player.addChatMessage(
                new ChatComponentTranslation("pe.ae.nei_nc_dropped", ncTotal - ncPlaced));
    }

    /**
     * Outputs replace the whole output region the same way and for the same reason: it has four pages of 32, and a
     * transfer that only wrote the first one silently shortened the pattern's product list. Anything past
     * {@link #OUTPUT_SIZE} is reported instead of being dropped without a word.
     */
    private void fillOutputs(String text) {
        if (!fillable()) return;
        List<ItemStack> stacks = decodeStacks(text, NEI_PAYLOAD_MAX);
        if (stacks == null) return;
        if (setting(SW_MERGE) != 0) stacks = merged(stacks);
        outputPage = 0;
        pushUndo();
        clearRegion(OUTPUT_START, OUTPUT_SIZE);
        int cell = 0, total = 0;
        for (ItemStack stack : stacks) {
            if (stack == null) continue;
            total++;
            if (cell >= OUTPUT_SIZE) continue;
            persistent.setInventorySlotContents(OUTPUT_START + cell, encoderGhost(stack));
            cell++;
        }
        if (cell < total) player.addChatMessage(
                new ChatComponentTranslation("pe.ae.nei_truncated", cell, total));
    }

    /**
     * Entries one NEI payload may carry. A recipe page can list more slots than the editor has cells, and refusing the
     * whole payload (the old cap was the region size) would then place nothing at all; the region size is enforced by
     * the placement loops above, which report the overflow instead.
     */
    private static final int NEI_PAYLOAD_MAX = 1024;

    /**
     * P2-CD "合并材料" (WCWT's {@code combine}): the recipe a NEI transfer brings in, folded the way
     * {@code NEIUtils.compress} folds it.
     *
     * <p>The entry is the transfer itself and nothing else. The list merged here is the decoded payload of
     * {@link #fillInputs}/{@link #fillOutputs}, which only {@link #ACTION_FILL_INPUTS} and {@link #ACTION_FILL_OUTPUTS}
     * reach, and the only sender of those two actions is {@code NeiTerminalBridge.overlayRecipe} - the NEI overlay of a
     * recipe page. The encoder ({@link #encode}) reads the ghost slots directly and never passes through this method,
     * so a grid the player placed by hand is never folded: there is exactly one call site per side, and neither of them
     * is an edit path. {@link #fillCrafting} (the crafting mode transfer) does not call it either, so a shaped recipe
     * keeps its nine cells.</p>
     *
     * <p>What it will not do, one line each - the first three are WCWT's own conditions:</p>
     * <ul>
     * <li>a fluid entry is copied through untouched ({@code FluidBridge.isFluid}, WCWT NEIUtils:20-23): fluids have no
     * stack limit to fit into, and their amount lives in the fluid, not in a stack size;
     * <li>two entries merge only when the item, the damage and the whole tag compound are equal
     * ({@link #sameItem}, WCWT's {@code isItemEqual && areItemStackTagsEqual}, NEIUtils:29-30);
     * <li>a sum above the single stack limit of the item stays two entries (NEIUtils:31-32, the item's own limit so an
     * InfiniStack limit is honoured);
     * <li>a count of zero is not merged and not folded away: in this codebase that zero is GregTech's "not consumed"
     * marker, which {@link #fillInputs} routes into the NC region instead of consuming it (WCWT discards it, NEIUtils:25
     * - the discard is what our NC region must not inherit).</li>
     * </ul>
     * The order of the first occurrences is kept, so the cells a player reads stay in recipe order.
     */
    static List<ItemStack> merged(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            if (stack == null) continue;
            if (stack.stackSize <= 0 || (AEIntegration.fluids() && FluidBridge.isFluid(stack))) {
                out.add(stack);
                continue;
            }
            boolean folded = false;
            for (int i = 0; i < out.size(); i++) {
                ItemStack kept = out.get(i);
                if (kept.stackSize <= 0 || !sameItem(kept, stack)) continue;
                // long, so a pair of int32 amounts cannot wrap before the limit is compared
                long sum = (long) kept.stackSize + stack.stackSize;
                if (sum > Math.max(1, kept.getMaxStackSize()) || sum > Integer.MAX_VALUE) continue;
                ItemStack grown = kept.copy();
                grown.stackSize = (int) sum;
                out.set(i, grown);
                folded = true;
                break;
            }
            if (!folded) out.add(stack);
        }
        return out;
    }

    /** WCWT's merge test and nothing more: same item, same damage, same tag compound. */
    private static boolean sameItem(ItemStack a, ItemStack b) {
        return a.getItem() == b.getItem() && a.getItemDamage() == b.getItemDamage()
                && ItemStack.areItemStackTagsEqual(a, b);
    }

    /** Every write path that replaces a region instead of a single cell starts by emptying it (:fillInputs/:fillOutputs). */
    private void clearRegion(int start, int size) {
        for (int i = 0; i < size; i++) persistent.setInventorySlotContents(start + i, null);
    }

    private static ItemStack single(ItemStack stack) {
        if (stack == null) return null;
        ItemStack value = stack.copy();
        value.stackSize = 1;
        return value;
    }

    /**
     * Ghost copy carrying its amount twice: in stackSize (a plain int in memory, MC ItemStack:42) and in the tag,
     * because the owning inventory saves through ItemStack.writeToNBT whose "Count" is a byte (MC ItemStack:178,
     * :195). Reads prefer the tag, so a stack whose byte was truncated still reports the amount that was set.
     */
    static ItemStack ghostStack(ItemStack stack, int amount) {
        if (stack == null) return null;
        ItemStack value = stack.copy();
        value.stackSize = Math.max(0, Math.min(Integer.MAX_VALUE, amount));
        NBTTagCompound tag = value.getTagCompound() == null ? new NBTTagCompound()
                : (NBTTagCompound) value.getTagCompound().copy();
        tag.setInteger(GHOST_COUNT, value.stackSize);
        value.setTagCompound(tag);
        return value;
    }

    /**
     * Amount of a ghost slot: the tag wins, plain recipe stacks fall back to their own stack size. Zero is a real
     * answer and not a clamp error: GT writes a "not consumed" recipe input as an item stack of size 0
     * (GTNEIDefaultHandler.FixedPositionedStack.isNotConsumed reads exactly that,
     * GT5-Unofficial-5.09.51.482 gregtech/nei/GTNEIDefaultHandler.java:546-548), so a ghost count of 0 has to survive
     * the round trip through the inventory and the snapshot instead of being raised to 1.
     */
    public static int ghostCount(ItemStack stack) {
        if (stack == null) return 0;
        NBTTagCompound tag = stack.getTagCompound();
        int amount = tag != null && tag.hasKey(GHOST_COUNT) ? tag.getInteger(GHOST_COUNT) : stack.stackSize;
        return Math.max(0, Math.min(Integer.MAX_VALUE, amount));
    }

    /**
     * True when a payload entry is a GT "not consumed" input: NEI hands it over as a stack of size 0
     * (GTNEIDefaultHandler.java:546-548 - {@code !isFluid() && item.stackSize == 0}), which is also how the GT pages
     * label it themselves ({@code drawNEIOverlayText("NC", stack)}, RecipeMapFrontend.java:330-334).
     */
    private static boolean isNotConsumed(ItemStack stack) {
        return stack != null && stack.stackSize <= 0;
    }

    /**
     * NEI payload entry: one recipe slot, capped by the item's own limit (InfiniStack raises it above 64). The lower
     * clamp is 0 rather than 1 so that a not-consumed entry keeps its marker instead of turning into a consumed input.
     */
    private static ItemStack recipeGhost(ItemStack stack) {
        if (stack == null) return null;
        ItemStack fluid = AEIntegration.fluids() ? FluidBridge.ghost(stack) : null;
        return fluid != null ? ghostStack(fluid, fluid.stackSize) : ghostStack(stack, ghostCount(stack));
    }

    /**
     * Recipe payload retains the complete identity NBT and integer amount. Oversized payloads are refused rather
     * than dropping tags that identify fluids or configured items.
     */
    static String encodeStacks(List<ItemStack> stacks) {
        return payload(stacks);
    }

    private static String payload(List<ItemStack> stacks) {
        NBTTagList list = new NBTTagList();
        for (ItemStack stack : stacks) {
            NBTTagCompound tag = new NBTTagCompound();
            if (stack != null) {
                ItemStack value = stack.copy();
                value.writeToNBT(tag);
                tag.setInteger("Count", ghostCount(stack));
            }
            list.appendTag(tag);
        }
        NBTTagCompound root = new NBTTagCompound();
        root.setTag("l", list);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            CompressedStreamTools.writeCompressed(root, out);
            String text = BaseEncoding.base64().encode(out.toByteArray());
            return text.length() <= MAX_PAYLOAD ? text : "";
        } catch (IOException ignored) {
            return "";
        }
    }

    /** Null entries preserve NEI's slot order; null is returned for a payload that cannot be trusted. */
    private static List<ItemStack> decodeStacks(String text) {
        return decodeStacks(text, INPUT_SIZE + NC_SIZE);
    }

    /**
     * The same codec with the caller's own entry cap. The clipboard needs the whole editor (256 + 128 + 9), which is
     * more than a NEI recipe payload may ever carry, so the cap is a parameter instead of one constant that would have
     * to be raised for everything.
     */
    private static List<ItemStack> decodeStacks(String text, int cap) {
        if (text == null || text.isEmpty()) return null;
        try {
            NBTTagCompound root = CompressedStreamTools.readCompressed(
                    new ByteArrayInputStream(BaseEncoding.base64().decode(text)));
            NBTTagList list = root == null ? null : root.getTagList("l", 10);
            if (list == null || list.tagCount() > cap) return null;
            List<ItemStack> stacks = new ArrayList<>();
            for (int i = 0; i < list.tagCount(); i++) stacks.add(Platform.loadItemStackFromNBT(list.getCompoundTagAt(i)));
            return stacks;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void markGhost(int slot, String text) {
        // W59: the bound is the end of the editors, not the end of the inventory - the cache area is real inventory
        // and must never be written as a ghost stack.
        if (!fillable() || slot < INPUT_START || slot >= EDITOR_END) return;
        List<ItemStack> entries = decodeStacks(text);
        if (entries == null || entries.size() != 1 || entries.get(0) == null) return;
        ItemStack stack = entries.get(0);
        if (slot >= NC_START) {
            if (AEIntegration.fluids() && FluidBridge.ghost(stack) != null) return;
            persistent.setInventorySlotContents(slot, ghostStack(stack, 1));
        } else {
            // P2-E H3: a drop into one of the two ghost regions passes the same choke point as a NEI transfer.
            persistent.setInventorySlotContents(slot, encoderGhost(stack));
        }
    }

    private static int clampPage(int page) { return clampPage(page, PAGE_COUNT); }

    /** Version of the same clamp for a region whose page count differs from the input region's. */
    private static int clampPage(int page, int pages) {
        return Math.max(0, Math.min(Math.max(1, pages) - 1, page));
    }

    /** Copies the cursor stack (or its AE2FC fluid ghost on shift) into a processing ghost slot. */
    private void setGhost(int slot, boolean fluid) {
        ItemStack held = player.inventory.getItemStack();
        if (held == null) { persistent.setInventorySlotContents(slot, null); return; }
        ItemStack template = held;
        if (AEIntegration.fluids() && (fluid || FluidBridge.isFluid(held)
                || held.hasTagCompound() && held.getTagCompound().getBoolean("DisplayOnly"))) {
            ItemStack converted = FluidBridge.ghost(held);
            if (converted != null) {
                template = converted;
                persistent.setInventorySlotContents(slot, ghostStack(template, ghostCount(converted)));
                return;
            }
        }
        // P2-E H3: the cursor drop of the two ghost regions, the third write path of a ghost cell.
        persistent.setInventorySlotContents(slot, ghostStack(GhostAlternatives.mapped(template, coldIngots()), ghostCount(held)));
    }

    /**
     * W58: one cell of the NC region from the cursor. The count stored is always 1, never the cursor stack size: the
     * region says "not consumed" and the encoder writes a Count 0 entry for whatever sits here, so letting the editor
     * hold "3" would only invite the player to think the number mattered. An empty hand empties the cell, exactly like
     * the ghost slots of the two other regions.
     */
    private void setNcGhost(int index) {
        if (index < 0 || index >= NC_SIZE) return;
        ItemStack held = player.inventory.getItemStack();
        if (held == null) {
            persistent.setInventorySlotContents(NC_START + index, null);
            return;
        }
        // Item entries only: an AE2FC fluid drop cannot be expressed in an item list with a count of 0 (the fluid
        // branch of :encode writes a pattern of its own and takes its cells from the two ghost regions), so it is
        // refused here with a word instead of being stored and then silently dropped at encoding time.
        if (AEIntegration.fluids() && FluidBridge.isFluid(held)) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.nc_no_fluid"));
            return;
        }
        persistent.setInventorySlotContents(NC_START + index, ghostStack(held, 1));
    }

    /**
     * AE2's right-click half of the fake slot table. The reference answer is one action with four branches, all keyed on
     * the cursor stack ({@code AEBaseContainer.doAction:688-708}, reached from
     * {@code AEBaseGui.handleMouseClick:460-472}, which maps a right click to {@code SPLIT_OR_PLACE_SINGLE}):
     *
     * <table>
     * <tr><th>cursor</th><th>cell</th><th>AE2</th><th>here</th></tr>
     * <tr><td>empty</td><td>empty</td><td>nothing</td><td>nothing</td></tr>
     * <tr><td>empty</td><td>holds n</td><td>n - 1 (and the slot empties at 0)</td><td>n - 1, and n == 1 empties the
     * cell</td></tr>
     * <tr><td>holds the same kind</td><td>holds n</td><td>n + 1, capped at maxStackSize</td><td>n + 1 with no 64 cap
     * (the cap is int32, like every other write of this editor)</td></tr>
     * <tr><td>holds something else</td><td>any</td><td>the cell becomes one of the held kind</td><td>the same</td></tr>
     * </table>
     *
     * <p><b>Why the decrement empties instead of writing 0.</b> These two regions have no zero: a count of 0 is GT's
     * "not consumed" marker and its home is the NC row ({@link #scaled} explains the same rule for the wheel). Emptying
     * the cell is what AE2's "slot goes empty when the count reaches 0" looks like from the player's side, and it keeps
     * a right click from ever turning a consumed ingredient into an NC one.</p>
     *
     * <p><b>Fluid.</b> AE2FC answers the same gesture with the amount of <em>one container</em>
     * ({@code FCContainerEncodeTerminal:150-159}, {@code Util.copyStackWithSize(stack, 1)}), not one of anything else.
     * Here that falls out of {@link #encoderGhost}: one size-1 copy of the cursor stack becomes either a plain item of
     * amount 1 or an AE2FC drop of one container's mB, so the step is whatever that cell's unit is.</p>
     */
    /**
     * One unit of a cursor stack, in the exact form a cell stores: a single item, or (for a fluid carrier) the AE2FC
     * drop of one container's milli-buckets. Independent implementation: the only thing taken from the reference mods is
     * the <em>rule</em> that one right click adds one container's worth for a fluid
     * ({@code FCContainerEncodeTerminal:150-159} documents it), not their code - the conversion, the hot-ingot mapping
     * and the bookkeeping-key stripping are this mod's own {@link #ghostStack}/{@link #oneOf} path.
     */
    private ItemStack unitOf(ItemStack held) {
        ItemStack one = GhostAlternatives.mapped(oneOf(held), coldIngots());
        if (one == null) return null;
        ItemStack drop = AEIntegration.fluids() ? FluidBridge.ghost(one) : null;
        return drop != null ? ghostStack(drop, ghostCount(drop)) : ghostStack(one, ghostCount(one));
    }

    private void ghostRightClick(int slot) {
        if (!fillable() || slot < INPUT_START || slot >= EDITOR_END) return;
        ItemStack held = player.inventory.getItemStack();
        ItemStack cell = persistent.getStackInSlot(slot);
        if (held == null) {
            if (cell == null) return;
            int current = ghostCount(cell);
            persistent.setInventorySlotContents(slot, current <= 1 ? null : ghostStack(cell, current - 1));
            return;
        }
        ItemStack unit = unitOf(held);
        if (unit == null) return;
        if (slot >= NC_START) {
            // The NC row holds a constant 1 per cell and refuses fluid (:setNcGhost), so a right click replaces the cell.
            if (AEIntegration.fluids() && FluidBridge.isFluid(unit)) {
                player.addChatMessage(new ChatComponentTranslation("pe.ae.nc_no_fluid"));
                return;
            }
            persistent.setInventorySlotContents(slot, ghostStack(oneOf(held), 1));
            return;
        }
        int step = ghostCount(unit);
        if (step <= 0) return;
        // One write either way: the cell is rebuilt with the summed amount, or the fresh unit is stored as it already is.
        // The previous shape built a unit ghost, read its amount and then built the stored ghost from it again, which cost
        // two extra copies and two extra tag copies per click.
        if (sameGhost(cell, unit)) {
            long sum = (long) ghostCount(cell) + step;
            persistent.setInventorySlotContents(slot, ghostStack(cell, (int) Math.min(Integer.MAX_VALUE, sum)));
        } else {
            persistent.setInventorySlotContents(slot, unit);
        }
    }

    /**
     * One unit of a cursor stack: a copy of size one with the editor's own bookkeeping keys stripped, so it can be
     * compared with a cell and stored without either side's amount leaking into the other's identity.
     */
    private static ItemStack oneOf(ItemStack stack) {
        if (stack == null) return null;
        ItemStack one = stack.copy();
        one.stackSize = 1;
        NBTTagCompound tag = one.getTagCompound();
        if (tag != null && (tag.hasKey(GHOST_COUNT) || tag.getBoolean("DisplayOnly"))) {
            tag = (NBTTagCompound) tag.copy();
            tag.removeTag(GHOST_COUNT);
            tag.removeTag("DisplayOnly");
            one.setTagCompound(tag.hasNoTags() ? null : tag);
        }
        return one;
    }

    /** True when a cell already holds the kind of thing {@code unit} is, ignoring the two amount carriers. */
    private static boolean sameGhost(ItemStack cell, ItemStack unit) {
        if (cell == null || unit == null) return false;
        if (cell.getItem() != unit.getItem() || cell.getItemDamage() != unit.getItemDamage()) return false;
        return ItemStack.areItemStacksEqual(oneOf(cell), oneOf(unit));
    }

    /** Wheel adjustment over the whole int32 range: "+n" / "-n" step, "*n" / "/n" scale. */
    private void scaleGhost(int slot, String text) {
        ItemStack ghost = persistent.getStackInSlot(slot);
        if (ghost == null) return;
        if ("clear".equals(text)) { persistent.setInventorySlotContents(slot, null); return; }
        int current = ghostCount(ghost);
        int size = scaled(current, text);
        if (size == current) return;
        persistent.setInventorySlotContents(slot, ghostStack(ghost, size));
    }

    /**
     * P2-E H1: one Shift+wheel tick on a ghost cell. The cell keeps its amount and takes the next alternative of its own
     * list, so the write is the ordinary ghost write of this class ({@link #ghostStack}: the item and the amount in the
     * same two places every other path uses) and the encoder later reads it like any other cell - nothing here is a
     * display-only layer.
     *
     * <p><b>Why the old wheel meaning is kept as the fallback.</b> Before this round Shift+wheel stepped the amount by
     * sixteen ({@link EncoderPanel#mouseWheel}). A cell with fewer than two alternatives has nothing to cycle, so it
     * still steps by sixteen - the gesture only changes meaning where it actually has one. The NC row is the exception:
     * its wheel did nothing at all before (the row is outside both ghost grids, EncoderPanel:318-325), and its amount is
     * a constant, so an NC cell without alternatives simply stays as it is.</p>
     */
    private void cycleGhost(int slot, String text) {
        if (!fillable()) return;
        // The editors only: NC_START..EDITOR_END is the NC row, the cache area past it is real inventory.
        if (slot < INPUT_START || slot >= EDITOR_END) return;
        int direction = "-".equals(text) ? -1 : 1;
        ItemStack current = persistent.getStackInSlot(slot);
        if (current == null) return;
        List<ItemStack> list = alternatives(slot, current);
        if (list.size() < 2) {
            rememberCycle(-1, 0, 0, "");
            if (slot < NC_START) {
                int size = scaled(ghostCount(current), (direction > 0 ? "+" : "-") + 16);
                if (size != ghostCount(current)) persistent.setInventorySlotContents(slot, ghostStack(current, size));
            }
            return;
        }
        ItemStack next = GhostAlternatives.step(list, current, direction);
        if (next == null) return;
        // The NC row says "not consumed" and its count is a constant 1; the two other regions keep their amount.
        persistent.setInventorySlotContents(slot,
                ghostStack(next, slot >= NC_START ? 1 : ghostCount(current)));
        rememberCycle(slot, GhostAlternatives.indexOf(list, next), list.size(),
                GhostAlternatives.encode(list.subList(0, Math.min(GhostAlternatives.SHIP_MAX, list.size()))));
    }

    /** The four snapshot fields of the last cycle, written together so the client can never label a cell it did not get. */
    private void rememberCycle(int slot, int index, int count, String list) {
        cycleSlot = slot;
        cycleIndex = index;
        cycleCount = count;
        cycleList = list;
    }

    /**
     * The alternatives of one cell, through {@link #alternativeCache}. The network is walked here and nowhere else in
     * the wheel path: the cache entry is reused for every later tick on the same cell and identity for
     * {@link #CANDIDATE_TTL_TICKS} ticks, so a scroll burst costs one walk, not one per notch.
     */
    private List<ItemStack> alternatives(int slot, ItemStack current) {
        Alternatives cached = alternativeCache.get(slot);
        if (cached != null && GhostAlternatives.sameIdentity(cached.base, current)
                && Math.abs(ticks - cached.built) <= CANDIDATE_TTL_TICKS)
            return cached.list;
        // "Really available" starts with "really readable": without EXTRACT this terminal does not show the network at
        // all (refresh builds no item view for it), so it must not offer alternatives out of a list it may not read.
        IStorageGrid storage = permission(SecurityPermissions.EXTRACT) ? storage() : null;
        IItemList<IAEItemStack> network = storage == null || storage.getItemInventory() == null
                ? null : storage.getItemInventory().getStorageList();
        List<ItemStack> list = GhostAlternatives.alternatives(current, network, coldIngots());
        if (alternativeCache.size() >= CANDIDATE_CACHE_MAX) alternativeCache.clear();
        alternativeCache.put(slot, new Alternatives(current.copy(), ticks, list));
        return list;
    }

    /**
     * P2-E H2: the Ctrl+Shift click of a NEI crafting page. The ingredients come out of the network into the manual 3x3
     * grid - the same grid the player works in, so the screen stays open and the recipe can be crafted right there - and
     * every cell the network cannot fill is registered for {@link #tickPendingGrid}.
     *
     * <p><b>It never removes anything the player put there.</b> A cell that already holds a different stack is skipped
     * instead of overwritten (the existing NEI crafting transfer replaces the whole grid, {@link #fillCrafting}); a cell
     * that holds the same stack is topped up to the recipe's amount. Nothing is stored into the network either, so an
     * interrupted pull can never cost more than what the network already handed over.</p>
     *
     * <p><b>Why the extraction is per cell and both modes.</b> SIMULATE answers what the network is willing to give
     * before anything moves (the same two step of {@link #missingOf}), so a cell that cannot be filled costs one query
     * and produces a registration instead of a half filled grid.</p>
     */
    private void pullRecipe(String text) {
        if (!fillable() || !permission(SecurityPermissions.EXTRACT)) return;
        IStorageGrid storage = storage();
        if (storage == null || storage.getItemInventory() == null) return;
        List<ItemStack> wanted = decodeStacks(text);
        if (wanted == null || wanted.size() != CRAFTING_GRID) return;
        PlayerSource source = new PlayerSource(player, host.actionHost());
        // A new pull replaces the previous registration: the grid it described is not the grid this one fills.
        clearPending();
        int filled = 0, missing = 0;
        for (int i = 0; i < CRAFTING_GRID; i++) {
            ItemStack want = wanted.get(i);
            if (want == null || want.stackSize <= 0) continue;
            ItemStack existing = crafting.getStackInSlot(i);
            if (existing != null && !sameItem(existing, want)) continue;
            int cap = Math.max(1, want.getMaxStackSize());
            int have = existing == null ? 0 : existing.stackSize;
            int need = Math.min(cap, want.stackSize) - have;
            if (need <= 0) { filled++; continue; }
            ItemStack moved = handOver(storage, source, want, need);
            if (moved != null) {
                if (existing == null) crafting.setInventorySlotContents(i, moved);
                else existing.stackSize += moved.stackSize;
            }
            int got = moved == null ? 0 : moved.stackSize;
            if (got >= need) { filled++; continue; }
            // The cell keeps what it is still short of, so a later arrival tops it up - one entry per cell, replaced,
            // never appended: the array cannot outgrow the grid.
            IAEItemStack wait = AEItemStack.create(single(want));
            wait.setStackSize(need - got);
            pendingFill[i] = new Pending(i, wait, ticks);
            missing++;
        }
        onCraftMatrixChanged(crafting);
        if (filled == 0 && missing == 0) player.addChatMessage(new ChatComponentTranslation("pe.ae.pull_none"));
        else player.addChatMessage(new ChatComponentTranslation("pe.ae.pull_done", filled, missing));
    }

    /**
     * Asks the network for {@code need} of {@code template} and, only when it has some, takes that many. SIMULATE first
     * for the reason {@link #missingOf} does it: the answer has to be the network's, not this class's guess.
     */
    private ItemStack handOver(IStorageGrid storage, PlayerSource source, ItemStack template, int need) {
        if (need <= 0) return null;
        IAEItemStack request = AEItemStack.create(single(template));
        request.setStackSize(need);
        IAEItemStack available = storage.getItemInventory().extractItems(request.copy(), Actionable.SIMULATE, source);
        if (available == null || available.getStackSize() <= 0) return null;
        request.setStackSize(Math.min(need, available.getStackSize()));
        IAEItemStack got = storage.getItemInventory().extractItems(request, Actionable.MODULATE, source);
        if (got == null || got.getItemStack() == null || got.getStackSize() <= 0) return null;
        ItemStack moved = got.getItemStack().copy();
        moved.stackSize = (int) Math.min(Integer.MAX_VALUE, got.getStackSize());
        return moved;
    }

    /**
     * P2-E H2b: one retry of the registered cells, once per {@link #MISSING_RETRY_TICKS} ticks. An entry dies when it is
     * older than {@link #MISSING_TTL_TICKS}, when the player replaced the cell's content (the registration described a
     * cell that no longer exists) or when the network finally can fill it.
     */
    private void tickPendingGrid() {
        if (pendingAt != 0 && ticks - pendingAt < MISSING_RETRY_TICKS) return;
        pendingAt = ticks;
        IStorageGrid storage = null;
        PlayerSource source = null;
        int settled = 0;
        for (int i = 0; i < pendingFill.length; i++) {
            Pending pending = pendingFill[i];
            if (pending == null) continue;
            if (ticks - pending.born > MISSING_TTL_TICKS) { pendingFill[i] = null; continue; }
            ItemStack existing = crafting.getStackInSlot(pending.slot);
            if (existing != null && !sameItem(existing, pending.want.getItemStack())) {
                pendingFill[i] = null;
                continue;
            }
            if (storage == null) {
                storage = storage();
                if (storage == null || storage.getItemInventory() == null) return;
                source = new PlayerSource(player, host.actionHost());
            }
            ItemStack sample = pending.want.getItemStack();
            int cap = Math.max(1, sample.getMaxStackSize());
            int have = existing == null ? 0 : existing.stackSize;
            int need = Math.min(cap, (int) Math.min(Integer.MAX_VALUE, pending.want.getStackSize())) - have;
            if (need <= 0) { pendingFill[i] = null; continue; }
            ItemStack moved = handOver(storage, source, sample, need);
            if (moved == null) continue;
            if (existing == null) crafting.setInventorySlotContents(pending.slot, moved);
            else existing.stackSize += moved.stackSize;
            pendingFill[i] = null;
            settled++;
        }
        if (settled > 0) {
            onCraftMatrixChanged(crafting);
            player.addChatMessage(new ChatComponentTranslation("pe.ae.pull_filled", settled));
        }
    }

    /** Drops every registration: the grid they describe is being replaced, or this session is ending. */
    private void clearPending() {
        for (int i = 0; i < pendingFill.length; i++) pendingFill[i] = null;
    }

    /** P2-E H3: true while the hot-ingot switch is on; the only reader of the setting, so the rule has one switch. */
    private boolean coldIngots() {
        return setting(SW_HOT_INGOT) != 0;
    }

    /**
     * P2-E H3: the single place a stack becomes the content of an encoder ghost cell, and therefore the single place the
     * hot-ingot switch acts on. The mapping itself is {@link GhostAlternatives#mapped} (GT's own unification table, see
     * there); this method only says where it applies: the two ghost regions and the NC row's neighbours, that is every
     * cell {@link #encode} reads into a pattern.
     *
     * <p>Deliberately not applied to the 3x3 manual grid ({@link #fillCrafting}, the player's own drops) - those cells
     * hold real items the player is crafting with, and swapping one there would trade an item he owns for another one -
     * and not to the NC row ({@link #setNcGhost}): a not-consumed entry is a machine catalyst, and rewriting it would
     * change which machine the pattern fits. With the switch off (its default) this method is {@link #recipeGhost} and
     * the round is byte for byte what it was.</p>
     */
    private ItemStack encoderGhost(ItemStack stack) {
        return recipeGhost(GhostAlternatives.mapped(stack, coldIngots()));
    }

    /**
     * Step protocol shared by the wheel and the typed amount panel: "+n" / "-n" step, "*n" / "/n" scale and "=n"
     * assigns, which is how the middle click writes an exact int32 amount. The result never leaves 1..MAX_VALUE.
     * <p>
     * The lower bound of 1 is deliberate and W58 kept it: this protocol writes the two ghost regions, and a 0 there is
     * not a small amount but a different meaning - "not consumed" - whose home is the NC region (:NC_START), which has
     * its own action and never comes through here. A wheel tick below 1 therefore has to be impossible in the normal
     * regions, or a consumed ingredient would turn into an NC one by a single notch and the pattern would change
     * meaning without the player asking for it.
     */
    static int scaled(int current, String text) {
        if (text == null || text.length() < 2) return current;
        long value;
        try {
            long amount = Long.parseLong(text.substring(1));
            char step = text.charAt(0);
            if (step == '=') value = amount;
            else if (step == '*') value = current * amount;
            else if (step == '/') { if (amount < 1) return current; value = (current + amount - 1) / amount; }
            else if (step == '+') value = current + amount;
            else if (step == '-') value = current - amount;
            else return current;
        } catch (NumberFormatException ignored) {
            return current;
        }
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE, value));
    }

    /**
     * W31 feature 4a: AE2's clear only empties the two grids (ContainerPatternTerm:503-514) - the pattern slot, the
     * output slot and the substitute/beSubstitute flags are untouched. Here the two grids are the 3x3 matrix (0..8) and
     * the two ghost regions; slots 9 and 10 keep their contents, so an encoded pattern stays readable and re-encodable.
     */
    private void clearEncoder() {
        if (!fillable()) return;
        pushUndo();
        // P2-E: the clear button empties the manual grid too, so a registration about one of its cells is void.
        clearPending();
        for (int i = 0; i < 9; i++) crafting.setInventorySlotContents(i, null);
        clearRegion(INPUT_START, INPUT_SIZE);
        clearRegion(OUTPUT_START, OUTPUT_SIZE);
        // W58: the NC region is part of the editing area, so the clear button empties it too - a "clear" that left nine
        // NC cells behind would silently keep an NC pattern alive under the next recipe. The multiply/divide tools are
        // the opposite case and deliberately skip it (:scaleEncoder): an NC cell has no amount to scale, and its count
        // is a constant 1 in the editor and 0 in the pattern whatever the factor says.
        clearRegion(NC_START, NC_SIZE);
        onCraftMatrixChanged(crafting);
    }

    /**
     * W31 feature 4b: every ghost of both editors scaled by one factor. "*n" multiplies, "/n" divides - the same prefix
     * syntax the wheel already uses ({@link #scaled}), now applied to the whole editor instead of one cell.
     *
     * <p>A slot that would leave the int range, or that is not divisible by the factor, is left as it is and counted;
     * AE2 refuses the whole grid in that case (ContainerPatternTerm:569-590 canMultiplyOrDivide), while per-slot
     * skipping keeps the rest of the pattern usable. A "not consumed" cell (count 0) has nothing to scale and is
     * skipped silently, which keeps GT's marker intact.</p>
     */
    private void scaleEncoder(String text) {
        if (!fillable() || text == null || text.length() < 2) return;
        boolean divide = text.charAt(0) == '/';
        if (!divide && text.charAt(0) != '*') return;
        int factor;
        try {
            factor = Integer.parseInt(text.substring(1));
        } catch (NumberFormatException ignored) {
            return;
        }
        if (factor < 1) return;
        pushUndo();
        int changed = 0, skipped = 0;
        for (int i = 0; i < INPUT_SIZE + OUTPUT_SIZE; i++) {
            int slot = i < INPUT_SIZE ? INPUT_START + i : OUTPUT_START + i - INPUT_SIZE;
            ItemStack ghost = persistent.getStackInSlot(slot);
            if (ghost == null) continue;
            int current = ghostCount(ghost);
            if (current <= 0) continue;
            if (divide) {
                if (current % factor != 0) { skipped++; continue; }
                persistent.setInventorySlotContents(slot, ghostStack(ghost, current / factor));
                changed++;
            } else {
                long value = (long) current * factor;
                if (value > Integer.MAX_VALUE) { skipped++; continue; }
                persistent.setInventorySlotContents(slot, ghostStack(ghost, (int) value));
                changed++;
            }
        }
        if (changed > 0) player.addChatMessage(new ChatComponentTranslation("pe.ae.scale_done", changed, factor));
        if (skipped > 0) player.addChatMessage(new ChatComponentTranslation("pe.ae.scale_skipped", skipped));
        else if (changed == 0) player.addChatMessage(new ChatComponentTranslation("pe.ae.scale_none"));
    }

    /**
     * P2-CD: the rotation plate and the {@link #SW_CYCLE} switch are two entry points of this one implementation, exactly the way
     * WCWT answers both of its controls with one {@code PatternTerminal.SwapOutputs} packet
     * (GuiComprehensiveWorkTerminal:1977 and :1994 both reach CPacketTerminalBtns:239). One rotation, one place.
     *
     * <p>The rotation is WCWT's {@code PatternScaling.rotate}: every occupied output cell takes the value of the next
     * occupied cell, wrapping around, so {@code [A, -, B]} becomes {@code [B, -, A]} instead of sliding the entries
     * into the gaps. Fewer than two occupied cells is nothing to promote and writes nothing. It acts on the editor's
     * output region - the very slots {@link #encode} reads - so the encoded pattern carries the rotated order and no
     * display state is involved. The cache area's already encoded patterns are not rewritten: the multiply/divide
     * tools of W31 do not touch them either, and rewriting a pattern in place per kind is a different operation.</p>
     */
    private void rotateOutputs() {
        if (!fillable()) return;
        List<ItemStack> outputs = new ArrayList<>(OUTPUT_SIZE);
        for (int i = 0; i < OUTPUT_SIZE; i++) outputs.add(persistent.getStackInSlot(OUTPUT_START + i));
        if (!rotateStacks(outputs)) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.rotate_none"));
            return;
        }
        pushUndo();
        for (int i = 0; i < OUTPUT_SIZE; i++) persistent.setInventorySlotContents(OUTPUT_START + i, outputs.get(i));
    }

    /** The rotation itself on plain stacks in slot order; {@link #rotateOutputs} is the only caller of it. */
    static boolean rotateStacks(List<ItemStack> outputs) {
        int occupied = 0;
        for (ItemStack stack : outputs) if (stack != null) occupied++;
        if (occupied < 2) return false;
        List<ItemStack> rotated = new ArrayList<>(outputs);
        for (int i = 0; i < outputs.size(); i++) {
            if (outputs.get(i) == null) continue;
            for (int j = 1; j < outputs.size(); j++) {
                ItemStack next = outputs.get((i + j) % outputs.size());
                if (next != null) { rotated.set(i, next); break; }
            }
        }
        for (int i = 0; i < outputs.size(); i++) outputs.set(i, rotated.get(i));
        return true;
    }

    /**
     * P2-CD "=1": every amount of the editor divided by the greatest common divisor of all of them, which is the
     * smallest whole number ratio of the pattern and never "set everything to one" - a 2:1 recipe stays 2:1. WCWT's
     * {@code PatternScaling.reduceRatio} is the reference and takes the divisor over both lists at once; the editor is
     * the unit of the operation, so a cell that cannot be divided leaves the whole pattern untouched instead of being
     * skipped cell by cell, which is what keeps the result a ratio rather than a pile of rounded numbers.
     *
     * <p>The divisor walk and the division are {@code long}: the cells are int32 amounts and a product or a sum over
     * them overflows an int long before the cap {@link #scaled} already guards. Every cell is proved divisible before
     * the first write, so the refusal is real and never a half applied ratio. A not-consumed cell keeps its zero and
     * takes no part in the ratio, exactly as {@link #scaleEncoder} leaves it alone and {@link #clearEncoder} is the one
     * tool that empties that region.</p>
     */
    private void reduceRatio() {
        if (!fillable()) return;
        long divisor = 0;
        int cells = 0;
        for (int i = 0; i < INPUT_SIZE + OUTPUT_SIZE; i++) {
            ItemStack ghost = persistent.getStackInSlot(i < INPUT_SIZE ? INPUT_START + i : OUTPUT_START + i - INPUT_SIZE);
            if (ghost == null) continue;
            int amount = ghostCount(ghost);
            if (amount <= 0) continue;
            cells++;
            divisor = divisor == 0 ? amount : greatestCommonDivisor(divisor, amount);
        }
        if (cells == 0) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.ratio_empty"));
            return;
        }
        if (divisor <= 1) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.ratio_coprime"));
            return;
        }
        for (int i = 0; i < INPUT_SIZE + OUTPUT_SIZE; i++) {
            int slot = i < INPUT_SIZE ? INPUT_START + i : OUTPUT_START + i - INPUT_SIZE;
            ItemStack ghost = persistent.getStackInSlot(slot);
            if (ghost == null || ghostCount(ghost) <= 0) continue;
            if (ghostCount(ghost) % divisor != 0) {
                player.addChatMessage(new ChatComponentTranslation("pe.ae.ratio_inexact"));
                return;
            }
        }
        pushUndo();
        for (int i = 0; i < INPUT_SIZE + OUTPUT_SIZE; i++) {
            int slot = i < INPUT_SIZE ? INPUT_START + i : OUTPUT_START + i - INPUT_SIZE;
            ItemStack ghost = persistent.getStackInSlot(slot);
            if (ghost == null) continue;
            int amount = ghostCount(ghost);
            if (amount <= 0) continue;
            int reduced = (int) (amount / divisor);
            if (reduced != amount) persistent.setInventorySlotContents(slot, ghostStack(ghost, reduced));
        }
        player.addChatMessage(new ChatComponentTranslation("pe.ae.ratio_done", cells, divisor));
    }

    private static long greatestCommonDivisor(long a, long b) {
        while (b != 0) {
            long rest = a % b;
            a = b;
            b = rest;
        }
        return a;
    }

    /**
     * P2-CD: the two attribute flags of the pattern being edited. {@code substitute} says the inputs may be replaced
     * by equivalent items and {@code beSubstitute} says the product may stand in for another pattern's product; both
     * are AE2's own tag keys with AE2's own meaning, already written by {@link #encode} and read back by
     * {@link #decodePattern}, so this only writes the value the next encoded pattern carries.
     *
     * <p>No permission is asked for: the flags are editor state, they touch no inventory and no world, and they can
     * only ever reach a pattern through a button that does ask for CRAFT. The value travels in the action text instead
     * of being negated here, so a client whose snapshot is a tick behind still writes the value it meant.</p>
     */
    private void setEncoderAttr(int index, boolean value) {
        if (index == ATTR_SUBSTITUTE) substitute = value;
        else if (index == ATTR_BE_SUBSTITUTE) beSubstitute = value;
    }

    /**
     * AE2's own "put an encoded pattern back in to keep editing it" trigger, which is the output slot of its pattern
     * terminal (appeng/parts/reporting/PartPatternTerminal.java:105-107, the Ex terminal at :100-104): as soon as that
     * slot holds an encoded pattern the pattern is read back into the editors, and the pattern stays in the slot. AE2
     * never moves it out - PartPatternTerminal.java:107-153 clears the grid and the output list and fills them again,
     * with no write back to the pattern slot - and its encoder rewrites whatever pattern that slot already holds in
     * place (ContainerPatternTerm.java:227-273), so decoding and re-encoding is a round trip on one item.
     */
    private void syncPatternOutput() {
        ItemStack current = persistent.getStackInSlot(PATTERN_OUTPUT);
        // MC ItemStack.areItemStacksEqual:410-420 compares item, size, damage and the whole tag compound, so this
        // fires once per pattern instead of once per tick.
        if (ItemStack.areItemStacksEqual(decodedPattern, current)) return;
        decodedPattern = copy(current);
        if (current == null) {
            // No decoded pattern owns the two flags any more, so the encoder is back to the defaults a fresh pattern
            // carries (ContainerPatternTerm.java:269-270 writes the terminal state, and both are false unless a
            // decoded pattern set them).
            substitute = false;
            beSubstitute = false;
            return;
        }
        decodePattern(current);
    }

    /** Reads one encoded pattern back into the editors; server side only, the client sees the snapshot (:refresh). */
    private void decodePattern(ItemStack pattern) {
        if (!(pattern.getItem() instanceof ICraftingPatternItem)) return;
        NBTTagCompound encoded = pattern.getTagCompound();
        if (encoded == null) return;
        boolean craft = encoded.getBoolean("crafting");
        substitute = encoded.getBoolean("substitute");
        beSubstitute = encoded.getBoolean("beSubstitute");
        List<ItemStack> in = patternEntries(encoded.getTagList("in", 10));
        List<ItemStack> out = patternEntries(encoded.getTagList("out", 10));
        // Both editors are emptied first, so no cell of the previous recipe can leak into the decoded one
        // (PartPatternTerminal.java:134-140 clears the grid and the output list before the fill loops at :142-152).
        for (int i = 0; i < 9; i++) crafting.setInventorySlotContents(i, null);
        for (int i = 0; i < INPUT_SIZE; i++) persistent.setInventorySlotContents(INPUT_START + i, null);
        for (int i = 0; i < OUTPUT_SIZE; i++) persistent.setInventorySlotContents(OUTPUT_START + i, null);
        // W58: the NC region is emptied as well, so decoding a plain pattern cannot leave the NC cells of the previous
        // one behind and turn the next encode into an NC pattern nobody asked for.
        clearRegion(NC_START, NC_SIZE);
        // AE2 resets the page here (setActivePage(0) at PartPatternTerminalEx.java:138) because its grid has two pages
        // and no page memory. This column has four pages per region and a player who parked on page 3, so the page is
        // kept and only pulled back when the decoded recipe does not reach it (:restorePage below).
        int keptInputPage = inputPage, keptOutputPage = outputPage;
        int droppedIn = 0, droppedOut = 0;
        if (craft) {
            // A crafting cell keeps the index it had in the tag, so a shaped recipe comes back in the same cells
            // (PatternHelper.java:80-91 loads its grid exactly that way). A cell holds one item
            // (fixCraftingRecipes, PartPatternTerminal.java:162-171).
            for (int i = 0; i < in.size(); i++) {
                ItemStack stack = in.get(i);
                if (stack == null) continue;
                if (i >= 9) { droppedIn++; continue; }
                crafting.setInventorySlotContents(i, single(stack));
            }
            // The result is never restored from the tag: CraftingManager recomputes it from the refilled grid
            // (:onCraftMatrixChanged -> CraftingManager.findMatchingRecipe).
            onCraftMatrixChanged(crafting);
        } else {
            // W58: the decoded NC entries (Count 0, read back by Platform.loadItemStackFromNBT as a stack of size 0)
            // go back into the NC region and not into the input grid, which is what closes the take-out-and-re-encode
            // loop: the editor state a decoded NC pattern produces is the state its encoder reads.
            List<ItemStack> consumed = new ArrayList<>();
            List<ItemStack> ncEntries = new ArrayList<>();
            for (ItemStack stack : in) {
                if (stack != null && stack.stackSize <= 0) ncEntries.add(stack);
                else consumed.add(stack);
            }
            droppedIn = refill(INPUT_START, INPUT_SIZE, consumed) + refillNc(ncEntries);
            droppedOut = refill(OUTPUT_START, OUTPUT_SIZE, out);
            persist();
        }
        inputPage = restorePage(keptInputPage, INPUT_START, INPUT_SIZE, INPUT_PAGE_SIZE);
        outputPage = restorePage(keptOutputPage, OUTPUT_START, OUTPUT_SIZE, OUTPUT_PAGE_SIZE);
        if (droppedIn > 0 || droppedOut > 0)
            player.addChatMessage(new ChatComponentTranslation("pe.ae.decode_truncated", droppedIn, droppedOut));
        else player.addChatMessage(new ChatComponentTranslation("pe.ae.decoded"));
        // The ghosts and both page numbers travel in the snapshot (:refresh), so the client has to be sent one now
        // instead of on the next 10 tick cadence, otherwise it keeps showing the page it was on.
        refresh();
    }

    /**
     * The page a decode should leave the column on: the one the player was on, pulled back to the last page that really
     * holds a cell. Decoding a short recipe while parked on page 4 would otherwise show four empty pages and look like
     * the decode failed.
     */
    private int restorePage(int wanted, int start, int size, int pageSize) {
        int last = 0;
        for (int i = size - 1; i >= 0; i--)
            if (persistent.getStackInSlot(start + i) != null) {
                last = i / pageSize;
                break;
            }
        return Math.max(0, Math.min(Math.min(wanted, last), Math.max(1, size / pageSize) - 1));
    }

    /**
     * Fills one ghost region from a decoded list. The index is kept and not compacted, so the encoder writes the same
     * list back (:patternTag walks every slot in order) and re-encoding an unchanged recipe is a fixed point. Returns
     * how many entries did not fit, which is the only thing truncation can cost: an entry is a ghost, never an item.
     */
    private int refill(int start, int size, List<ItemStack> stacks) {
        int dropped = 0;
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            if (stack == null) continue;
            if (i >= size) { dropped++; continue; }
            persistent.setInventorySlotContents(start + i, ghostEntry(stack));
        }
        return dropped;
    }

    /**
     * The NC counterpart of {@link #refill}: same index keeping, but every cell is written as a ghost of one. The
     * decoded amount is always 0 - that is what made the entry an NC entry - and the region shows 1 because the region
     * is what carries the meaning; keeping the 0 in the cell would print "NC" on a cell that is labelled by its row
     * already, and letting the amount through would invite a wheel to move it.
     */
    private int refillNc(List<ItemStack> stacks) {
        int dropped = 0;
        for (int i = 0; i < stacks.size(); i++) {
            ItemStack stack = stacks.get(i);
            if (stack == null) continue;
            if (i >= NC_SIZE) { dropped++; continue; }
            persistent.setInventorySlotContents(NC_START + i, ghostStack(stack, 1));
        }
        return dropped;
    }

    /** Occupied cells of the NC region, i.e. how many not-consumed entries the NC button would write. */
    private int ncCells() {
        int cells = 0;
        for (int i = 0; i < NC_SIZE; i++) if (persistent.getStackInSlot(NC_START + i) != null) cells++;
        return cells;
    }

    /**
     * One pattern list as plain stacks, indexed like the list itself. The amount is the custom int "Count" the encoder
     * writes beside the vanilla stack (appeng/util/Platform.java:1820-1824) and the decoder reads back over the vanilla
     * byte (Platform.java:1812-1818), so amounts above 127 survive. An empty cell is written as an empty compound
     * (:patternTag) and stays a null at its own index; AE2's own loader drops those cells instead
     * (PatternHelper.java:364-366), which is why the pattern terminal only keeps grid positions when it can build
     * PatternHelper first (:107-122) and loses them when it falls back to that loader.
     */
    private static List<ItemStack> patternEntries(NBTTagList list) {
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);
            stacks.add(tag.hasNoTags() ? null : tag.hasKey("Cnt") && AEIntegration.fluids()
                    ? FluidBridge.readPatternEntry(tag) : Platform.loadItemStackFromNBT(tag));
        }
        return stacks;
    }

    /**
     * Ghost form of one decoded cell. Its amount is the whole point of the ghost helpers (:ghostStack/ghostCount):
     * the count rides in stackSize and the tag, so a decoded amount above a byte lands as a ghost count instead of a
     * byte clamp. An AE2FC fluid entry arrives as its own ItemFluidDrop stack - the fluid sits in its "Fluid" tag
     * (ItemFluidDrop.java:88-97), the amount in the count - so it is already the fluid ghost and needs no conversion.
     */
    private static ItemStack ghostEntry(ItemStack stack) {
        return stack == null ? null : ghostStack(stack, ghostCount(stack));
    }

    /**
     * Encodes the editing area into slot 10. AE2 rewrites a pattern that already sits in that slot in place and only
     * takes a blank from the input slot when the slot is empty (ContainerPatternTerm.java:227-250, the tag write at
     * :253-273 lands on the very stack that was in the slot), which is what makes decode -> edit -> encode a round
     * trip on one item: nothing has to be carried out to the inventory and back in.
     * <p>
     * W49/W58: a not-consumed (NC) input makes the output an {@link ItemNCEncodedPattern} - with at least one ordinary
     * ingredient beside it - and the NC cells are written as Count 0 entries. The NC cells are the cells of the NC
     * region (:NC_START, the button of this commit) plus, for patterns whose state predates that region, any zero-count
     * ghost left behind in the input region. Everything else - the blank pattern charge, the refill, the in-place
     * overwrite and the kind guard - is unchanged.
     */
    private void encode(boolean craft) {
        encode(craft, false, DELIVER_NONE);
    }

    /**
     * @param withNc true only for the NC encode button ({@link #ACTION_ENCODE_NC}): the cells of the NC region join the
     *               pattern as Count 0 entries. The plain button passes false and is then not allowed to look at the
     *               region at all - it does not write it, does not clear it and does not even test it - so a recipe
     *               filled from NEI and encoded with the plain button yields byte for byte the pattern it yielded
     *               before the region existed.
     */
    private void encode(boolean craft, boolean withNc) {
        encode(craft, withNc, DELIVER_NONE);
    }

    /** The two encode buttons of the window ({@code 6} and {@code 7}) hand the modifiers over in the action text. */
    private static final int DELIVER_NONE = 0, DELIVER_SLOT = 1, DELIVER_ALL_BLANKS = 3;

    /** Maps an encode action's text to the delivery it asks for; anything unknown (or empty) is the plain encode. */
    private static int deliveryOf(String text) {
        return "1".equals(text) ? DELIVER_SLOT : "3".equals(text) ? DELIVER_ALL_BLANKS : DELIVER_NONE;
    }

    /**
     * @param delivery one of {@link #DELIVER_NONE} (the pattern stays in slot 10), {@link #DELIVER_SLOT} (the pattern
     *                 moves into the player inventory, AE2's {@code encodeAndMoveToInventory:199-214}) or
     *                 {@link #DELIVER_ALL_BLANKS} (the same, and the whole blank stack of slot 9 is consumed into the
     *                 moved stack). AE2FC exposes exactly these three as {@code PatternTerminal.Encode} values 0/1/3
     *                 (CPacketFluidPatternTermBtns:133-139), and this terminal reaches them with Shift and Ctrl+Shift on
     *                 its two encode buttons. Delivery runs last, after the upload switch had its say: a pattern that an
     *                 automatic upload already moved is no longer in slot 10 and leaves nothing behind.
     */
    private void encode(boolean craft, boolean withNc, int delivery) {
        if (!permission(SecurityPermissions.CRAFT)) return;
        // AE2 and AE2FC keep the mode as a switch (the tab), this window as two buttons. The mode is still what decides
        // whether the tools of the column mean anything (a rotate of the output column is meaningless for a crafting
        // pattern), so the last one used travels back in the snapshot and the client greys the tools with it.
        lastEncodeMode = craft ? MODE_CRAFTING : MODE_PROCESSING;
        ItemStack blank = persistent.getStackInSlot(PATTERN_BLANK);
        ItemStack required = AEApi.instance().definitions().materials().blankPattern().maybeStack(1).orNull();
        boolean hasBlank = blank != null && required != null
                && blank.getItem() == required.getItem() && blank.getItemDamage() == required.getItemDamage();
        NBTTagList inputs = new NBTTagList(), outputs = new NBTTagList();
        // A cell whose ghost count is zero is the player asking for a not-consumed (NC) input. With at least one
        // consumed input beside it the whole pattern becomes an NC pattern (ItemNCEncodedPattern): the NC cells are
        // written as real entries with Count 0 (:patternTag) and NCPatternDetails hides them from the planner, because a
        // planner cannot price an input that is never consumed. Nobody else leases it either: the interface lends the
        // copy itself on each push, records the hand-over in its own ledger (NCProcessor.lend, persisted under
        // NCProcessor.LEDGER_KEY) and takes it back once the machine can spare it (NCProcessor.pollRecall).
        // NC patterns retain their item catalysts alongside fluid drops. AE2FC's inventory adaptor dispatches
        // the drops to fluid handlers while the Yuheng lease supplies the catalysts separately.
        int notConsumed = 0, ncCount = 0;
        boolean nc = false;
        boolean hasFluid = false;
        if (craft) {
            ItemStack resultStack = result.getStackInSlot(0);
            if (resultStack == null) return;
            for (int i = 0; i < 9; i++) inputs.appendTag(patternTag(crafting.getStackInSlot(i), false));
            outputs.appendTag(patternTag(resultStack, false));
        } else {
            boolean hasInput = false, hasOutput = false;
            // Scan both sides: pure fluid processing uses AE2FC's codec; NC processing retains the NC wrapper.
            if (AEIntegration.fluids()) {
                for (int i = 0; i < INPUT_SIZE; i++) hasFluid |= FluidBridge.isFluid(persistent.getStackInSlot(INPUT_START + i));
                for (int i = 0; i < OUTPUT_SIZE; i++) hasFluid |= FluidBridge.isFluid(persistent.getStackInSlot(OUTPUT_START + i));
            }
            for (int i = 0; i < INPUT_SIZE; i++) {
                ItemStack stack = persistent.getStackInSlot(INPUT_START + i);
                if (stack != null && ghostCount(stack) <= 0) notConsumed++;
                else hasInput |= stack != null;
            }
            // A positive count, not merely an occupied cell: :patternTag drops a zero cell, so a 0-count output ghost
            // would otherwise pass this gate and leave the pattern with an empty "out" list - a charged blank that can
            // never produce anything. An NC cell is an input-only notion, and this is where that asymmetry is enforced.
            for (int i = 0; i < OUTPUT_SIZE; i++) {
                ItemStack stack = persistent.getStackInSlot(OUTPUT_START + i);
                hasOutput |= stack != null && ghostCount(stack) > 0;
            }
            // The NC row is read here and nowhere else; the plain button answers 0 without touching the inventory.
            ncCount = withNc ? ncCells() : 0;
            if (!hasInput || !hasOutput) {
                // A pattern needs one input the planner can price: NC inputs are exactly what NCPatternDetails hides
                // from the planner, so an all-NC input list would be dead on arrival. Said out loud only when the NC
                // cells are what explains the refusal.
                if (!hasInput && hasOutput && notConsumed + ncCount > 0)
                    player.addChatMessage(new ChatComponentTranslation("pe.ae.encode_need_input"));
                return;
            }
            // A zero-count ghost left in the input region keeps the W49 trigger alive, which is what makes a pattern
            // encoded before the region existed re-encodable; the region itself only counts when its button was pressed.
            nc = (notConsumed > 0 || ncCount > 0) && AEContent.ncPattern != null;
            // An NC button on an empty region is not an error: it encodes the plain pattern those cells describe and
            // says so, which is more forgiving than refusing a press of "encode" the player just made.
            if (withNc && ncCount == 0)
                player.addChatMessage(new ChatComponentTranslation("pe.ae.encode_nc_empty"));
            for (int i = 0; i < INPUT_SIZE; i++)
                inputs.appendTag(patternTag(persistent.getStackInSlot(INPUT_START + i), nc));
            // Region order, appended after the consumed inputs: the encoder writes a Count 0 entry per occupied cell,
            // whatever amount the editor happens to show there, and :refillNc puts them back in that same order.
            // withNc is tested again here on purpose: a legacy zero-count ghost in the input region turns nc on even
            // for the plain button, and that button must still not read a single cell of the region.
            if (nc && withNc) {
                for (int i = 0; i < NC_SIZE; i++) {
                    ItemStack stack = persistent.getStackInSlot(NC_START + i);
                    if (stack != null) inputs.appendTag(patternTag(stack, 0, true));
                }
            }
            for (int i = 0; i < OUTPUT_SIZE; i++)
                outputs.appendTag(patternTag(persistent.getStackInSlot(OUTPUT_START + i), false));
        }
        ItemStack encoded;
        if (nc) encoded = new ItemStack(AEContent.ncPattern);
        else if (hasFluid) encoded = FluidBridge.pattern();
        else encoded = AEApi.instance().definitions().items().encodedPattern().maybeStack(1).orNull();
        if (encoded == null) return;
        if (hasFluid && !nc) {
            inputs = new NBTTagList(); outputs = new NBTTagList();
            for (int i = 0; i < INPUT_SIZE; i++) inputs.appendTag(FluidBridge.patternTag(persistent.getStackInSlot(INPUT_START + i)));
            for (int i = 0; i < OUTPUT_SIZE; i++) outputs.appendTag(FluidBridge.patternTag(persistent.getStackInSlot(OUTPUT_START + i)));
        }
        // Overwrite the decoded pattern in place, but never swap a pattern of one kind for the other: a fluid pattern
        // (AE2FC) and a plain encoded pattern are different items and each can only carry its own entries. That case
        // asks the player to take the old pattern out first, which keeps the item from being dropped anywhere.
        ItemStack occupied = persistent.getStackInSlot(PATTERN_OUTPUT);
        if (occupied != null && occupied.getItem() != encoded.getItem()) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.encode_kind"));
            return;
        }
        if (occupied == null && !hasBlank) return;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("in", inputs); tag.setTag("out", outputs); tag.setBoolean("crafting", craft);
        // Decoded values are written back so editing an encoded pattern keeps its substitution semantics
        // (ContainerPatternTerm.java:269-270 serialises the terminal state the same way).
        tag.setBoolean("substitute", substitute); tag.setBoolean("beSubstitute", beSubstitute);
        // AE2 writes the author of every pattern it encodes (ContainerPatternTerm.java:271) and AE2FC stamps it on both
        // of its paths (FCContainerEncodeTerminal:260-266, :275). A pattern without one cannot be told apart from a
        // hand-written tag, and AE2 strips the key before comparing two patterns (PatternHelper.java:70-72), so it never
        // becomes part of an identity - which NCPatternDetails copies for its own cache key.
        tag.setString("author", player.getCommandSenderName());
        encoded.setTagCompound(tag);
        if (hasFluid && !nc) {
            // The one flag of the encoder that only AE2FC's codec can carry is passed *through* it: its writeToStack
            // replaces the whole tag, so the three keys written above have to travel in as arguments and come back out
            // of the call (FluidBridge.encodePattern writes them back after the codec ran).
            encoded = FluidBridge.encodePattern(encoded, inputs, outputs, beSubstitute, setting(SW_MERGE) != 0,
                    substitute, craft, player.getCommandSenderName());
            if (encoded == null) return;
        }
        boolean tookBlank = occupied == null;
        if (tookBlank) persistent.decrStackSize(PATTERN_BLANK, 1);
        persistent.setInventorySlotContents(PATTERN_OUTPUT, encoded);
        // The pattern that was just written must not be decoded straight back into the editors.
        decodedPattern = copy(encoded);
        // Encoding is finished - slot 10 holds the pattern and slot 9 has been charged - and only now is the network
        // asked for exactly the one blank that charge took, so the slot returns to the level it had instead of the cap
        // the manual button fills to (:refillBlanks). Silent by design (the refill sends no chat, no interruption and
        // no error if the network has none), and server side only: :encode is reachable through :action, which the
        // server owns, and fillBlanks already answers 0 for an empty network.
        if (tookBlank) fillBlanks(1);
        // Only a cell that really was left out is reported: an NC pattern carries its cells, so there is nothing to warn
        // about there (the success message names the cells that are now leased instead). The NC region counts here as
        // well, so a fluid pattern that swallowed the NC cells is reported instead of silently dropping them.
        int leased = notConsumed + ncCount;
        if (leased > 0) player.addChatMessage(
                new ChatComponentTranslation(nc ? "pe.ae.encode_nc_pattern" : "pe.ae.encode_nc", leased));
        // P3-3: an NC pattern that also carries fluid keeps AE2's int "Count" entries (see :patternTag) instead of
        // AE2FC's long "Cnt" ones, because the NC wrapper is parsed by AE2's own reader and NCPatternDetails - which
        // reads Count through Platform.loadItemStackFromNBT - is what gives the pattern its not-consumed semantics.
        // Rounding to AE2FC's codec here would drop that semantics, so the two features stay apart and the player is
        // told which one won. Amounts above 2^31 mB were never reachable anyway: the int is the ceiling for the drops.
        if (hasFluid && nc) player.addChatMessage(new ChatComponentTranslation("pe.ae.encode_nc_fluid"));
        // A2: the last step of a successful encode is the delivery, so nothing above can ever miss it and nothing after
        // it can: the pattern is written, the blank is charged, and only then does the upload switch decide whether the
        // pattern also leaves the encoder. It is the same resolver the manual button uses.
        autoUpload();
        // Alignment (Encode 1/3 of AE2FC): the two modifiers of the encode buttons move the written pattern into the
        // player inventory, optionally swallowing the rest of the blank stack the way AE2's encodeWholeStack does.
        if (delivery != DELIVER_NONE) deliverEncoded(delivery == DELIVER_ALL_BLANKS);
        // P2-CD: the cycling switch is the automatic entry point of the rotation the ⇄ plate performs by hand, and it
        // steps *after* the pattern was written: the order the pattern carries is the one the editor showed when the
        // button was pressed, and the next encode is the one that uses the next order. A crafting pattern has a single
        // result and no output column, so only the processing path rotates - and rotateOutputs stays the one writer.
        if (!craft && setting(SW_CYCLE) != 0) rotateOutputs();
    }

    /**
     * AE2 alignment: {@code encodeAndMoveToInventory} (ContainerPatternTerm.java:199-214) plus AE2FC's third value
     * ("encode all and move", CPacketFluidPatternTermBtns:137 -> FCContainerEncodeTerminal:330-343).
     *
     * <p>The pattern of slot 10 goes into the player inventory and whatever the inventory refuses is dropped at the
     * player's feet, which is the rule AE2 uses for the same case (:208-210). With {@code wholeStack} the blank stack of
     * slot 9 is consumed into the moved stack first - one encoded pattern plus every blank that was left - which is what
     * makes "encode into my bag" usable when a stack of blanks is being worked through. Both slots are written by this
     * method only after the inventory accepted the stack, so a full inventory cannot delete a pattern.</p>
     */
    private void deliverEncoded(boolean wholeStack) {
        ItemStack output = persistent.getStackInSlot(PATTERN_OUTPUT);
        if (output == null) return;
        ItemStack moving = output.copy();
        ItemStack blanks = wholeStack ? persistent.getStackInSlot(PATTERN_BLANK) : null;
        if (blanks != null) moving.stackSize += blanks.stackSize;
        if (!player.inventory.addItemStackToInventory(moving)) player.entityDropItem(moving, 0F);
        persistent.setInventorySlotContents(PATTERN_OUTPUT, null);
        if (blanks != null) persistent.setInventorySlotContents(PATTERN_BLANK, null);
        // The decode cache must not point at a pattern that is no longer in the slot, or the next sync would read it
        // back into the editors from a stack nobody can see.
        decodedPattern = null;
    }

    /**
     * AE2FC's "fluid prioritized" switch ({@code PatternTerminal.Prioritize}, :148-153): one pass over both ghost
     * regions that puts the fluid cells in front (switch on) or the item cells in front (switch off), keeping the order
     * inside each group and leaving the empty cells at the end. The reference mod does this on its single 9/32 cell grid
     * (FCFluidEncodeTerminal:189-217); here the two regions are 256 and 128 cells over four pages each, so the pass runs
     * over the whole region and not over the visible page - a page-local sort would put the next page out of order and
     * the pages would stop being one sequence.
     *
     * <p>The switch only says which order a sort produces; the sort itself is a click, exactly like the reference mod,
     * whose value 2 is the "sort now" gesture and whose 0/1 only records the preference. Nothing here is reported when
     * a region holds fewer than two groups: the click merely rewrote what was already there.</p>
     */
    private void sortEncoderFluids() {
        if (!fillable()) return;
        boolean fluidsFirst = setting(SW_PRIORITIZE) != 0;
        int moved = 0;
        for (int region = 0; region < 2; region++) {
            int start = region == 0 ? INPUT_START : OUTPUT_START;
            int size = region == 0 ? INPUT_SIZE : OUTPUT_SIZE;
            List<ItemStack> first = new ArrayList<>(), second = new ArrayList<>();
            int lastOccupied = -1;
            for (int i = 0; i < size; i++) {
                ItemStack stack = persistent.getStackInSlot(start + i);
                if (stack == null) continue;
                lastOccupied = i;
                boolean fluid = AEIntegration.fluids() && FluidBridge.isFluid(stack);
                if (fluid == fluidsFirst) first.add(stack); else second.add(stack);
            }
            first.addAll(second);
            // Only the span that was occupied is rewritten: the rest of the region is already empty, and clearing 384
            // slots to re-write twenty of them was the cost of this click. The tail is still emptied explicitly, because
            // a previous sort may have left a cell past the new end.
            for (int i = 0; i < first.size(); i++) persistent.setInventorySlotContents(start + i, first.get(i));
            for (int i = first.size(); i <= lastOccupied; i++) persistent.setInventorySlotContents(start + i, null);
            moved += first.size();
        }
        player.addChatMessage(new ChatComponentTranslation("pe.ae.prioritize_done", moved));
    }

    private static NBTTagCompound itemTag(ItemStack stack) {
        NBTTagCompound tag = new NBTTagCompound();
        if (stack != null) stack.writeToNBT(tag);
        return tag;
    }

    /**
     * The state of every visible encoder cell, in the order {@code ghosts} then {@code outputGhosts} travel
     * ({@link #GHOST_MISSING} / {@link #GHOST_STORED} / {@link #GHOST_CRAFTABLE} / {@link #GHOST_EMPTY}).
     *
     * <p>Two lookups per cell and no crafting grid calls: the network's own storage list already answers both halves -
     * a craftable flag means "a pattern produces it" and a positive amount means "it is in stock" - which is the same
     * source {@link #craftable} and the storage grid's "+" label read. A fluid cell can only be in stock or missing: a
     * fluid pattern's craftability is AE2FC's business and is not a flag this side can read off a fluid stack.</p>
     */
    private byte[] ghostStates(Map<IAEItemStack, IAEItemStack> stock, Set<String> fluidStock) {
        byte[] state = new byte[INPUT_PAGE_SIZE + OUTPUT_PAGE_SIZE];
        java.util.Arrays.fill(state, GHOST_EMPTY);
        for (int i = 0; i < INPUT_PAGE_SIZE; i++)
            state[i] = ghostState(persistent.getStackInSlot(INPUT_START + inputPage * INPUT_PAGE_SIZE + i), stock,
                    fluidStock);
        for (int i = 0; i < OUTPUT_PAGE_SIZE; i++)
            state[INPUT_PAGE_SIZE + i] = ghostState(
                    persistent.getStackInSlot(OUTPUT_START + outputPage * OUTPUT_PAGE_SIZE + i), stock, fluidStock);
        return state;
    }

    private static byte ghostState(ItemStack ghost, Map<IAEItemStack, IAEItemStack> stock, Set<String> fluidStock) {
        if (ghost == null || ghostCount(ghost) <= 0) return GHOST_EMPTY;
        if (AEIntegration.fluids() && FluidBridge.isFluid(ghost)) {
            net.minecraftforge.fluids.FluidStack fluid = FluidBridge.fluid(ghost);
            String name = fluid == null || fluid.getFluid() == null ? null : fluid.getFluid().getName();
            return name != null && fluidStock.contains(name) ? GHOST_STORED : GHOST_MISSING;
        }
        IAEItemStack held = stock.get(normalized(AEItemStack.create(oneOf(ghost))));
        if (held == null) return GHOST_MISSING;
        // Craftable outranks stored: the wash exists so the two material bookmarks can be pressed without thinking, and a
        // bookmark is for what still has to be arranged by hand. An item that already has a pattern is one the network
        // builds on request, in stock or not - listing it as a material to fetch would only duplicate a solved problem.
        if (held.isCraftable()) return GHOST_CRAFTABLE;
        return held.getStackSize() > 0 ? GHOST_STORED : GHOST_MISSING;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Encoder undo (Ctrl+Z)
    // ---------------------------------------------------------------------------------------------------------------

    /** How many edits the encoder column can step back. Three is what fits without a memory knob to explain. */
    private static final int UNDO_DEPTH = 3;
    /**
     * The editor states pushed before a destructive edit. A compound per step (the three ghost regions as written by
     * {@link #itemTag}, the 3x3 grid and the two attribute flags), oldest dropped once {@link #UNDO_DEPTH} is reached.
     * It lives on the container and not on the host: it is the history of this session, and two players sharing one
     * block terminal are already excluded by the single-session rule.
     */
    private final ArrayDeque<NBTTagCompound> undoStack = new ArrayDeque<>();

    private NBTTagList regionTag(int start, int size) {
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < size; i++) list.appendTag(itemTag(persistent.getStackInSlot(start + i)));
        return list;
    }

    private void restoreRegion(NBTTagList list, int start, int size) {
        for (int i = 0; i < size; i++)
            persistent.setInventorySlotContents(start + i,
                    i < list.tagCount() ? Platform.loadItemStackFromNBT(list.getCompoundTagAt(i)) : null);
    }

    /** Records the editor as it is now; called by every tool that is about to overwrite it. */
    private void pushUndo() {
        NBTTagCompound state = new NBTTagCompound();
        state.setTag("in", regionTag(INPUT_START, INPUT_SIZE));
        state.setTag("out", regionTag(OUTPUT_START, OUTPUT_SIZE));
        state.setTag("nc", regionTag(NC_START, NC_SIZE));
        NBTTagList grid = new NBTTagList();
        for (int i = 0; i < 9; i++) grid.appendTag(itemTag(crafting.getStackInSlot(i)));
        state.setTag("grid", grid);
        state.setBoolean("substitute", substitute);
        state.setBoolean("beSubstitute", beSubstitute);
        undoStack.push(state);
        while (undoStack.size() > UNDO_DEPTH) undoStack.removeLast();
    }

    /**
     * Ctrl+Z on the encoder column. The clear, the factors, the rotation, the ratio tool and the three NEI fills all
     * overwrite the editing area in one stroke, and none of them had a way back - the one gesture a self-drawn editor
     * owes a player. {@link #UNDO_DEPTH} steps are kept, newest first.
     */
    private void undoEncoder() {
        if (!fillable()) return;
        NBTTagCompound state = undoStack.poll();
        if (state == null) {
            player.addChatMessage(new ChatComponentTranslation("pe.ae.undo_none"));
            return;
        }
        restoreRegion(state.getTagList("in", 10), INPUT_START, INPUT_SIZE);
        restoreRegion(state.getTagList("out", 10), OUTPUT_START, OUTPUT_SIZE);
        restoreRegion(state.getTagList("nc", 10), NC_START, NC_SIZE);
        NBTTagList grid = state.getTagList("grid", 10);
        for (int i = 0; i < 9; i++)
            crafting.setInventorySlotContents(i,
                    i < grid.tagCount() ? Platform.loadItemStackFromNBT(grid.getCompoundTagAt(i)) : null);
        substitute = state.getBoolean("substitute");
        beSubstitute = state.getBoolean("beSubstitute");
        onCraftMatrixChanged(crafting);
        player.addChatMessage(new ChatComponentTranslation("pe.ae.undo_done", undoStack.size()));
    }

    /**
     * Ctrl+left click on an editor cell: an input cell moves into the not-consumed row, an NC cell moves back into the
     * first free input cell. The rows are one thought apart (the same ingredient, consumed or not), so the gesture is
     * the shortest path between them; the amounts are the region's own (1 in the NC row, unchanged on the way back).
     */
    private void toggleGhostNc(int slot) {
        if (!fillable()) return;
        if (slot >= INPUT_START && slot < INPUT_START + INPUT_SIZE) {
            ItemStack moved = persistent.getStackInSlot(slot);
            if (moved == null) return;
            if (AEIntegration.fluids() && FluidBridge.isFluid(moved)) {
                player.addChatMessage(new ChatComponentTranslation("pe.ae.nc_no_fluid"));
                return;
            }
            int free = -1;
            for (int i = 0; i < NC_SIZE && free < 0; i++)
                if (persistent.getStackInSlot(NC_START + i) == null) free = i;
            if (free < 0) {
                player.addChatMessage(new ChatComponentTranslation("pe.ae.nc_full"));
                return;
            }
            pushUndo();
            persistent.setInventorySlotContents(slot, null);
            persistent.setInventorySlotContents(NC_START + free, ghostStack(moved, 1));
            return;
        }
        if (slot >= NC_START && slot < NC_START + NC_SIZE) {
            ItemStack moved = persistent.getStackInSlot(slot);
            if (moved == null) return;
            int free = -1;
            for (int i = 0; i < INPUT_SIZE && free < 0; i++)
                if (persistent.getStackInSlot(INPUT_START + i) == null) free = i;
            if (free < 0) {
                player.addChatMessage(new ChatComponentTranslation("pe.ae.input_full"));
                return;
            }
            pushUndo();
            persistent.setInventorySlotContents(slot, null);
            persistent.setInventorySlotContents(INPUT_START + free, encoderGhost(ghostStack(moved, 1)));
        }
    }

    /**
     * Pattern payload of one ghost slot. The amount goes into an int "Count" tag, the exact key AE2 695 reads back
     * before it builds the AEItemStack (appeng/util/Platform.java:1812-1818 load, :1820-1824 write;
     * appeng/helpers/PatternHelper.java:82, :97 and :119, :122 consume it), so no count clamp to a byte is needed.
     * The ghost bookkeeping key is stripped so it never becomes part of the encoded item's identity.
     *
     * @param keepZero true when the cell is an NC input of an NC pattern: the item identity is written with Count 0
     *                 instead of dropping the cell, so the pattern still carries the not-consumed ingredient
     */
    private static NBTTagCompound patternTag(ItemStack stack, boolean keepZero) {
        return stack == null ? new NBTTagCompound() : patternTag(stack, ghostCount(stack), keepZero);
    }

    /**
     * The same writer with the amount given by the caller, which is how the NC region forces the Count 0 that makes an
     * entry "not consumed" no matter what amount the editor shows for that cell.
     */
    private static NBTTagCompound patternTag(ItemStack stack, int amount, boolean keepZero) {
        NBTTagCompound tag = new NBTTagCompound();
        if (stack == null) return tag;
        // A zero-count cell is a not-consumed (NC) marker, not an ordinary ingredient. AE2 695 itself has no such
        // notion (appeng/api/networking/crafting/ICraftingPatternDetails.java:28-102 declares no consumed flag and the
        // crafting tree is built from getCondensedInputs, PatternHelper.java:135), so this mod's own
        // ItemNCEncodedPattern carries it: with keepZero the cell is written as its item identity plus Count 0, which
        // NCPatternDetails.isNC reads back through Platform.loadItemStackFromNBT as a stack of size 0. Without keepZero
        // (an output cell, a crafting-grid cell, or a cell that has to be skipped) it stays the empty compound that
        // already stands for an empty cell (:914 patternEntries) instead of becoming one consumed item.
        if (amount <= 0 && !keepZero) return tag;
        ItemStack value = stack.copy();
        NBTTagCompound own = value.getTagCompound();
        if (own != null && own.hasKey(GHOST_COUNT)) {
            own = (NBTTagCompound) own.copy();
            own.removeTag(GHOST_COUNT);
            if (AEIntegration.fluids() && FluidBridge.isFluid(value)) own.removeTag("DisplayOnly");
            value.setTagCompound(own.hasNoTags() ? null : own);
        }
        value.writeToNBT(tag);
        tag.setInteger("Count", amount);
        return tag;
    }

    private void transferFluid(IAEFluidStack selected, int slot, boolean batch) {
        IStorageGrid grid = storage();
        if (grid == null || !AEIntegration.fluids()) return;
        TerminalFluidTransfer.transfer(player, slot, grid.getFluidInventory(), selected, batch,
                permission(SecurityPermissions.INJECT), permission(SecurityPermissions.EXTRACT),
                new PlayerSource(player, host.actionHost()));
    }

    /**
     * Guarantees that the snapshot fits the wire format. The compound's length is a java short (PacketBuffer:95 writes
     * it, :105-114 reads it back), so a larger tag arrives as a negative length, readTag returns null and the terminal
     * dies on the client. Nothing here is estimated: the tag is serialised into a throw away buffer first, and while it
     * does not fit {@link #SNAPSHOT_BUDGET} the least important parts are dropped - alerts, then the plan cells, then
     * the missing rows - re-measuring after each step. A trimmed snapshot still carries the order, its totals, its CPU
     * list and its byte cost, which is everything the panel needs to keep working; {@code trimmed} tells the GUI to say
     * so and {@code noticesTotal} how many alert rows were dropped.
     *
     * <p>P2-F puts the status face of the panel into the same chain instead of beside it. Level 4 drops the job stacks
     * of the status rows and level 5 the CPU rows themselves, in the order the two faces share: the row list of the CPU
     * band is the last thing either face gives up, because it is the band the panel exists to show, while the item tag
     * of a row is the most expensive field on that row (an id, a damage value and a tag compound against three
     * numbers) and the one a player can do without - "CPU #1 left 240/1000, 76%" still answers "what is it doing". The
     * step is placed after the plan and missing levels because it can only ever appear on the status face, which has no
     * plan and no missing list at all; those two levels are therefore empty in that mode and the numbering is common
     * to both faces.</p>
     *
     * <p>Level 6 is the new hard floor: a compound rebuilt from the header fields alone. The chain above is a sequence
     * of drops and each of them could in principle stop short, so the guarantee "the worst case is a header, never an
     * oversized packet" is kept by not re-measuring a tag that is already bounded by construction. It is unreachable in
     * practice (24 CPU rows are about 2 KB against a 28 KB budget), which is exactly why it must not be a comment
     * saying so.</p>
     *
     * @return the tag to send: the same instance unless level 6 fired, in which case a freshly built header compound.
     */
    private static NBTTagCompound fitSnapshot(NBTTagCompound tag) {
        if (snapshotBytes(tag) <= SNAPSHOT_BUDGET) return tag;
        // W48: the result rows of the network search go first - one page of eight is the cheapest thing in the compound
        // to lose, and the counts, the page number and the indexing progress next to them survive, so the panel still
        // knows what it found and can simply ask for the page again. Level 1 of the chain below is untouched.
        NBTTagCompound search = tag.getCompoundTag("search");
        if (search.getTagList("rows", 10).tagCount() > 0) {
            search.setTag("rows", new NBTTagList());
            search.setInteger("rowsTrimmed", 1);
            if (snapshotBytes(tag) <= SNAPSHOT_BUDGET) return tag;
        }
        NBTTagList notices = tag.getTagList("notices", 10);
        if (notices.tagCount() > 1) {
            NBTTagList newest = new NBTTagList();
            newest.appendTag(notices.getCompoundTagAt(0));
            tag.setTag("notices", newest);
            tag.setInteger("noticesTotal", notices.tagCount());
            tag.setInteger("trimmed", 1);
            if (snapshotBytes(tag) <= SNAPSHOT_BUDGET) return tag;
        }
        // The three confirm levels sit behind "is there an order at all": the status face ships no craft block, and it
        // used to be an early return - which would have skipped the two levels below it.
        if (tag.hasKey("craft", 10)) {
            NBTTagCompound craft = tag.getCompoundTag("craft");
            if (craft.hasKey("pages", 10)) {
                NBTTagCompound pages = craft.getCompoundTag("pages");
                if (pages.getTagList("craft", 10).tagCount() > 0 || pages.getTagList("stored", 10).tagCount() > 0) {
                    pages.setTag("craft", new NBTTagList());
                    pages.setTag("stored", new NBTTagList());
                    tag.setInteger("trimmed", 2);
                    if (snapshotBytes(tag) <= SNAPSHOT_BUDGET) return tag;
                }
            }
            if (craft.getTagList("missing", 10).tagCount() > 0) {
                craft.setTag("missing", new NBTTagList());
                tag.setInteger("trimmed", 3);
                if (snapshotBytes(tag) <= SNAPSHOT_BUDGET) return tag;
            }
        }
        // P2-F level 4: the job stacks of the status rows. Measured before and after, because this is the one new field
        // of the new face that is large enough to matter on its own.
        NBTTagCompound status = tag.getCompoundTag("status");
        NBTTagList statusRows = status.getTagList("cpus", 10);
        boolean droppedOutputs = false;
        for (int i = 0; i < statusRows.tagCount(); i++) {
            NBTTagCompound row = statusRows.getCompoundTagAt(i);
            if (!row.hasKey("out")) continue;
            row.removeTag("out");
            droppedOutputs = true;
        }
        if (droppedOutputs) {
            tag.setInteger("trimmed", 4);
            if (snapshotBytes(tag) <= SNAPSHOT_BUDGET) return tag;
        }
        // Level 5: the CPU rows of both faces. Keeping the head of the list keeps every shipped row index pointing at
        // the CPU it names (submitCraft resolves the index against the full list), and the counts beside the rows say
        // how many were dropped.
        boolean capped = capRows(tag.getCompoundTag("craft"), "cpus") | capRows(status, "cpus");
        if (capped) {
            tag.setInteger("trimmed", 5);
            if (snapshotBytes(tag) <= SNAPSHOT_BUDGET) return tag;
        }
        // Level 6: nothing left to drop, so the header is what travels.
        return headerOnly(tag);
    }

    /** Keeps the first {@link #CPU_BUDGET_ROWS} rows of a CPU list; true when it actually dropped any. */
    private static boolean capRows(NBTTagCompound owner, String key) {
        if (owner == null) return false;
        NBTTagList rows = owner.getTagList(key, 10);
        if (rows.tagCount() <= CPU_BUDGET_ROWS) return false;
        NBTTagList head = new NBTTagList();
        for (int i = 0; i < CPU_BUDGET_ROWS; i++) head.appendTag(rows.getCompoundTagAt(i));
        owner.setTag(key, head);
        return true;
    }

    /**
     * Last resort of {@link #fitSnapshot}: a compound built from the fields every reader of a snapshot needs to keep
     * working at all - the window and version the client answers with (ClientAENetwork:26, TerminalGui.send), the mode
     * and state of the panel, and the online/readable/fluids answers the panels gate on. Everything else is a list, a
     * stack or a page of one, and every list has an empty default, so a reader that gets this compound draws an empty
     * terminal instead of a broken one. Its size does not depend on the network: it is these eight scalars and nothing
     * else, which is what makes "the worst case is the header" a bound and not a hope.
     */
    private static NBTTagCompound headerOnly(NBTTagCompound source) {
        NBTTagCompound head = new NBTTagCompound();
        head.setInteger("fluidClickAck", source.getInteger("fluidClickAck"));
        head.setInteger("window", source.getInteger("window"));
        head.setInteger("version", source.getInteger("version"));
        head.setInteger("panelMode", source.getInteger("panelMode"));
        head.setInteger("craftState", source.getInteger("craftState"));
        head.setBoolean("online", source.getBoolean("online"));
        head.setBoolean("readable", source.getBoolean("readable"));
        head.setBoolean("fluidsEnabled", source.getBoolean("fluidsEnabled"));
        head.setInteger("trimmed", 6);
        return head;
    }

    /**
     * Compressed size of the tag exactly as it goes on the wire: the encoder gzips the compound and prefixes it with its
     * length (PacketBuffer:94-96), so the writer index of a throw away buffer is the number the header has to hold. The
     * second compression this costs per snapshot is the price of never sending an oversized one.
     */
    private static int snapshotBytes(NBTTagCompound tag) {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            ByteBufUtils.writeTag(buffer, tag);
            return buffer.readableBytes();
        } finally {
            buffer.release();
        }
    }

    /** Sorted+filtered item view of the previous refresh and the fold of the inputs it was built from. */
    private List<IAEItemStack> itemViewCache;
    private long itemViewKey = Long.MIN_VALUE;

    /**
     * Cheap identity of one item row, for the two folds of {@link #refresh}: item instance, damage, amount, the tag
     * object (by identity) and AE2's craftable flag. Everything a row can show comes from these five, and nothing here
     * allocates.
     */
    private static long viewHash(IAEItemStack stack) {
        if (stack == null) return 0;
        ItemStack view = stack.getItemStack();
        long hash = view == null || view.getItem() == null ? 0 : view.getItem().hashCode();
        hash = 31 * hash + (view == null ? 0 : view.getItemDamage());
        hash = 31 * hash + stack.getStackSize();
        hash = 31 * hash + (view == null || !view.hasTagCompound() ? 0
                : System.identityHashCode(view.getTagCompound()));
        return 31 * hash + (stack.isCraftable() ? 1 : 0);
    }

    /**
     * One row of the merged storage area; exactly one of the two references is set. It exists so the two channels can be
     * ordered, paged and shipped as one list without either of them losing its own type.
     */
    private static final class StorageRow {
        final IAEItemStack item;
        final IAEFluidStack fluid;

        StorageRow(IAEItemStack item, IAEFluidStack fluid) {
            this.item = item;
            this.fluid = fluid;
        }
    }

    /**
     * Merges the two already-sorted lists into one. Pinned items keep their place at the head of the item list and are
     * emitted before any fluid (a shortlist entry is the one thing the player already decided about), then the two lists
     * interleave by the same key the player picked, so "sort by name" reads as one alphabetical list across both kinds.
     * The pass is linear: both inputs arrived sorted, so nothing is compared twice.
     */
    private List<StorageRow> mergeRows(List<IAEItemStack> items, List<IAEFluidStack> fluids, Set<IAEItemStack> pinned) {
        List<StorageRow> rows = new ArrayList<>(items.size() + fluids.size());
        int i = 0, f = 0;
        while (i < items.size() && pinned.contains(items.get(i))) rows.add(new StorageRow(items.get(i++), null));
        // One channel filtered away needs no merge at all.
        if (!AEIntegration.fluids() || typeFilter == TYPE_ITEMS || fluids.isEmpty()) {
            for (; i < items.size(); i++) rows.add(new StorageRow(items.get(i), null));
            return rows;
        }
        if (items.isEmpty()) {
            for (; f < fluids.size(); f++) rows.add(new StorageRow(null, fluids.get(f)));
            return rows;
        }
        while (i < items.size() && f < fluids.size()) {
            int cmp = compareKinds(items.get(i), fluids.get(f));
            if (sortDir < 0) cmp = -cmp;
            if (cmp <= 0) rows.add(new StorageRow(items.get(i++), null));
            else rows.add(new StorageRow(null, fluids.get(f++)));
        }
        for (; i < items.size(); i++) rows.add(new StorageRow(items.get(i), null));
        for (; f < fluids.size(); f++) rows.add(new StorageRow(null, fluids.get(f)));
        return rows;
    }

    /** The sort key read across the two channels: the same three options, with the fluid name standing in for the item one. */
    private int compareKinds(IAEItemStack item, IAEFluidStack fluid) {
        if (sortBy == SORT_COUNT) return ExactAmounts.get(item).compareTo(ExactAmounts.get(fluid));
        if (sortBy == SORT_MOD) return modId(item).compareToIgnoreCase(fluidModId(fluid));
        String left = item == null || item.getItemStack() == null ? "" : item.getItemStack().getDisplayName();
        String right = fluid == null || fluid.getFluidStack() == null ? "" : fluid.getFluidStack().getLocalizedName();
        return left.compareToIgnoreCase(right);
    }

    /**
     * Order of one item row of the storage view. The direction is applied by the caller, which swaps the arguments, so
     * a descending view is the ascending one read backwards and never a second implementation of the same order.
     */
    private static int compareItems(IAEItemStack a, IAEItemStack b, int sortBy) {
        if (sortBy == SORT_COUNT) return ExactAmounts.get(a).compareTo(ExactAmounts.get(b));
        if (sortBy == SORT_MOD) return modId(a).compareToIgnoreCase(modId(b));
        return a.getItemStack().getDisplayName().compareToIgnoreCase(b.getItemStack().getDisplayName());
    }

    /**
     * Order of one fluid row: the same three keys, with the fluid name standing in for the item name.
     */
    private static int compareFluids(IAEFluidStack a, IAEFluidStack b, int sortBy) {
        if (sortBy == SORT_COUNT) return ExactAmounts.get(a).compareTo(ExactAmounts.get(b));
        if (sortBy == SORT_MOD) return fluidModId(a).compareToIgnoreCase(fluidModId(b));
        return a.getFluidStack().getLocalizedName().compareToIgnoreCase(b.getFluidStack().getLocalizedName());
    }

    /**
     * The storage grid's search query. Plain text keeps the pinyin aware behaviour it always had ({@link NeCharBridge});
     * the four prefixes are the whole syntax, each meaning what it already means elsewhere in this window:
     *
     * <ul>
     * <li>{@code @mod} narrows to one mod (the same mod id the "sort by mod" order reads),</li>
     * <li>{@code #n} asks for at least n in stock,</li>
     * <li>{@code !term} excludes a term instead of requiring it,</li>
     * <li>{@code $} keeps only rows a pattern can produce - the flag behind the type filter's "craftable" entry.</li>
     * </ul>
     *
     * <p>Tokens are space separated and combine with AND, so {@code @gregtech !dust $} reads "gregtech things that are
     * not dust and have a pattern". A term that starts with one of the four characters and carries nothing after it is
     * ignored rather than treated as text, which is what makes a half typed query behave like an empty one.</p>
     */
    static final class Query {
        final String text;
        final String mod;
        final boolean negate;
        final boolean craftOnly;
        final long atLeast;

        private Query(String text, String mod, boolean negate, boolean craftOnly, long atLeast) {
            this.text = text;
            this.mod = mod;
            this.negate = negate;
            this.craftOnly = craftOnly;
            this.atLeast = atLeast;
        }

        static Query parse(String raw) {
            ItemQuery q = ItemQuery.parse(raw);
            long atLeast = -1;
            for (String count : q.counts()) {
                try {
                    atLeast = Math.max(0, Long.parseLong(count));
                } catch (NumberFormatException ignored) {
                    // 保持原行为：非法值吞掉，且保留上一个有效值
                }
            }
            return new Query(q.text(), q.mod(), q.negated(), q.flag(), atLeast);
        }

        boolean matchesItem(IAEItemStack stack, ICraftingGrid craftGrid) {
            if (stack == null) return false;
            if (craftOnly && !craftable(stack, craftGrid)) return false;
            if (atLeast >= 0 && stack.getStackSize() < atLeast) return false;
            if (mod != null && !ModNames.matches(modId(stack), mod)) return false;
            // The name is only fetched when there is a term to compare against: a plain query with no text used to build
            // one display name per item per refresh, which on a large network was the second largest allocation here.
            if (text.isEmpty()) return true;
            return termMatches(stack.getItemStack().getDisplayName());
        }

        boolean matchesFluid(IAEFluidStack stack) {
            if (stack == null || stack.getFluidStack() == null) return false;
            // A fluid has no item pattern to read, so the craftable prefix can never be satisfied and excludes it.
            if (craftOnly) return false;
            if (atLeast >= 0 && ExactAmounts.get(stack).compareTo(java.math.BigInteger.valueOf(atLeast)) < 0)
                return false;
            if (mod != null && !containsIgnoreCase(fluidModId(stack), mod)) return false;
            if (text.isEmpty()) return true;
            return termMatches(stack.getFluidStack().getLocalizedName());
        }

        /**
         * {@code haystack.contains(needle)} ignoring case, without allocating a lower-cased copy of either side. The
         * obvious form lowered the query <em>per row</em> as well as the row's mod id, which on a ten thousand row list
         * refreshed twice a second is twenty thousand throw-away strings a second for a substring test.
         */
        private static boolean containsIgnoreCase(String haystack, String needle) {
            return ItemQuery.containsIgnoreCase(haystack, needle);
        }

        private boolean termMatches(String name) {
            if (text.isEmpty()) return true;
            boolean hit = NeCharBridge.matches(name, text);
            return negate ? !hit : hit;
        }
    }

    /**
     * Mod id of an item row. {@link Platform#getModId(IAEItemStack)} reads it off the AEItemStack itself
     * (Platform:776-783, a cast to AEItemStack), so a foreign implementation falls back to its item class name rather
     * than throwing out of a comparator in the middle of a snapshot.
     */
    private static String modId(IAEItemStack stack) {
        if (stack instanceof AEItemStack) return Platform.getModId(stack);
        ItemStack item = stack == null ? null : stack.getItemStack();
        return item == null || item.getItem() == null ? "" : item.getItem().getClass().getName();
    }

    /**
     * Mod of a fluid row. Forge gives a fluid a name and a block and no owner (Fluid:167, :177), so the block class
     * stands in for the mod - every mod that adds fluids brings its own block class - and a blockless fluid is ordered
     * by its own name.
     */
    private static String fluidModId(IAEFluidStack stack) {
        FluidStack fluidStack = stack == null ? null : stack.getFluidStack();
        Fluid fluid = fluidStack == null ? null : fluidStack.getFluid();
        if (fluid == null) return "";
        return fluid.getBlock() == null ? fluid.getName() : fluid.getBlock().getClass().getName();
    }

    /**
     * Acknowledgement counter of the fluid row click ({@link #action}, the {@code action == 9} branch). The client can
     * predict neither the cursor nor the slots that conversion writes, so it does not replay the placement click it
     * buffered until this number moves past the one it read (TerminalGui#sendFluidClick). It travels with every
     * snapshot - the header-only fallback included, because a snapshot trimmed by the budget must still be able to
     * release that wait - and it grows for a refused row as well: a stale index is dropped, and a client waiting for an
     * answer it will never get is a window that swallows every click of its own inventory.
     */
    private int fluidClickAck;

    /**
     * One snapshot of this container. Both lists are built in the same three steps - collect what the query and the
     * type filter admit, order that list by (sortBy, sortDir), cut the visible page out of it - and the page number is
     * clamped against the filtered list. That is why W43 changed no paging: the page sizes 54 and 8 and the page
     * arithmetic below are exactly the ones they were, only the list they are applied to is now sorted and filtered.
     */
    public void refresh() {
        itemView.clear(); fluidView.clear(); interfaces.clear();
        IGridNode node = node();
        IStorageGrid storage = node == null || node.getGrid() == null ? null : node.getGrid().getCache(IStorageGrid.class);
        boolean online = node != null && node.isActive() && storage != null;
        boolean readable = online && permission(SecurityPermissions.EXTRACT);
        boolean buildable = online && permission(SecurityPermissions.BUILD);
        NBTTagCompound tag = new NBTTagCompound();
        // The craft flag and the "craftable only" filter answer the same question, so the grid is resolved once,
        // before the list the filter cuts.
        ICraftingGrid craftGrid = online ? node.getGrid().getCache(ICraftingGrid.class) : null;
        boolean mayCraft = readable && permission(SecurityPermissions.CRAFT);
        List<IAEItemStack> items = new ArrayList<>();
        // AE2 alignment: the three states painted under the encoder cells ask "does the network hold this, and can it
        // make it" for every visible cell. Both answers come from the storage list itself - an entry with a positive
        // amount is a stock entry and an entry with AE2's own craftable flag (:craftable) can be built - so one pass
        // over the unfiltered list fills a map that the cell walk then queries. The map is keyed by
        // {@link #normalized}, and AE2's identity for a stack is its definition alone (AEItemStack.hashCode:426-428,
        // equals:431-433), so the amount never has to match.
        Map<IAEItemStack, IAEItemStack> stock = new HashMap<>();
        Set<String> fluidStock = new HashSet<>();
        /** Fold of the unfiltered storage list, and of the shortlist: the two inputs of the sorted-view cache below. */
        long storageFold = 1125899906842597L;
        long pinsHash = pins.size();
        for (ItemStack pin : pins) pinsHash = 31 * pinsHash + (pin == null || pin.getItem() == null ? 0 : viewHash(AEItemStack.create(pin)));
        Query query = Query.parse(search);
        if (readable) {
            IItemList<IAEItemStack> list = storage.getItemInventory().getStorageList();
            // The 64 character cap on the query is enforced where it arrives (:action action 0) and by the text field.
            for (IAEItemStack stack : list) {
                // The map is keyed by the list entry itself, not by a normalised copy: AE2's identity for a stack is its
                // definition alone (AEItemStack.hashCode:426-428, equals:431-433, both size independent), so a copy per
                // entry per refresh bought nothing and cost one allocation per item, twice a second.
                stock.put(stack, stack);
                // Fold of the whole list, used below to decide whether the sorted view has to be rebuilt at all. It reads
                // only the fields that can change what a row looks like, and nothing here serialises.
                storageFold = 31 * storageFold + viewHash(stack);
                // The essentia view is a view of the fluid channel, so the item list steps aside for it exactly as it
                // does for "fluids only".
                if (typeFilter == TYPE_FLUIDS || typeFilter == TYPE_ESSENTIA) continue;
                if ((stack.getStackSize() > 0 || stack.isCraftable()) && query.matchesItem(stack, craftGrid))
                    // A reference, not a copy: this list is sorted and then thrown away except for one page, which is
                    // copied at the boundary below. Copying all of it first was the single largest allocation of a
                    // refresh on a large network.
                    items.add(stack);
            }
            // A filter cuts the whole list before the page is taken from it, so page 1 of a filtered view really is page
            // 1 of that view and not a filtered page 1 of the unfiltered one. "Craftable" is this file's single
            // definition of the word (:craftable) and stays independent of the CRAFT permission, which only decides
            // whether the craft button may be offered below.
            if (typeFilter == TYPE_CRAFTABLE) {
                List<IAEItemStack> kept = new ArrayList<>();
                for (IAEItemStack stack : items) if (craftable(stack, craftGrid)) kept.add(stack);
                items = kept;
            } else if (typeFilter == TYPE_NBT) {
                List<IAEItemStack> kept = new ArrayList<>();
                for (IAEItemStack stack : items) {
                    ItemStack view = stack.getItemStack();
                    if (view != null && view.hasTagCompound()) kept.add(stack);
                }
                items = kept;
            }
        }
        // Order is a display preference and never touches the paging: the page below is cut from the list as sorted.
        // Pinned items float above the sort (the shortlist is the one thing the player already decided about), and the
        // comparator stays a total order by falling back to the requested sort inside each group.
        //
        // The sort is the expensive half of a refresh (O(n log n) display-name comparisons against a thousand row list),
        // so it is skipped when nothing that decides the order changed: the fold of the stored list, the three display
        // preferences, the query and the shortlist. A hit reuses the previous sorted list; a miss sorts and remembers it.
        long viewKey = ((storageFold * 31 + sortBy) * 31 + sortDir) * 31 + typeFilter;
        viewKey = ((viewKey * 31 + search.hashCode()) * 31 + pinsHash) * 31 + (readable ? 1 : 0);
        Set<IAEItemStack> pinned = readable ? pinSet() : java.util.Collections.emptySet();
        if (readable && viewKey == itemViewKey && itemViewCache != null) {
            items = itemViewCache;
        } else {
            items.sort((a, b) -> {
                boolean pa = pinned.contains(a), pb = pinned.contains(b);
                if (pa != pb) return pa ? -1 : 1;
                return sortDir < 0 ? compareItems(b, a, sortBy) : compareItems(a, b, sortBy);
            });
            itemViewCache = readable ? items : null;
            itemViewKey = readable ? viewKey : Long.MIN_VALUE;
        }
        // ---- the merged storage area -------------------------------------------------
        // Items and fluids are one list from here on. Both kinds are sorted first, each with the comparison its own
        // channel uses, so merging them is a single linear pass and never a second O(n log n). A page is
        // STORAGE_PAGE_SIZE rows of that list, whatever mix of kinds it happens to hold; the `order` array tells the
        // client which kind each page position is, and itemView/fluidView keep their old meaning of "the item rows of
        // this page" / "the fluid rows of this page", both in merged order.
        List<IAEFluidStack> fluids = new ArrayList<>();
        if (readable && typeFilter != TYPE_ITEMS && AEIntegration.fluids() && storage.getFluidInventory() != null) {
            for (IAEFluidStack stack : storage.getFluidInventory().getStorageList()) {
                // The same pass feeds the cell states: a fluid with a positive amount is one a fluid cell can draw on.
                if (ExactAmounts.get(stack).signum() > 0 && stack.getFluidStack() != null
                        && stack.getFluidStack().getFluid() != null)
                    fluidStock.add(stack.getFluidStack().getFluid().getName());
                // The essentia view only lists TE's aspect gasses; every other fluid row is filtered out here rather
                // than in the client, because the page has to be cut from the filtered list to page correctly.
                if (typeFilter == TYPE_ESSENTIA) {
                    if (!AEIntegration.essentia() || !EssentiaBridge.isEssentia(stack.getFluidStack())) continue;
                }
                if (ExactAmounts.get(stack).signum() > 0
                        && query.matchesFluid(stack)
                        && (typeFilter != TYPE_NBT || stack.getFluidStack().tag != null)
                        && typeFilter != TYPE_CRAFTABLE) fluids.add(stack.copy());
            }
            fluids.sort((a, b) -> sortDir < 0 ? compareFluids(b, a, sortBy) : compareFluids(a, b, sortBy));
        }
        List<StorageRow> rows = mergeRows(items, fluids, pinned);
        itemPage = Math.min(itemPage, Math.max(0, (rows.size() - 1) / STORAGE_PAGE_SIZE));
        int from = itemPage * STORAGE_PAGE_SIZE, to = Math.min(rows.size(), from + STORAGE_PAGE_SIZE);
        int[] order = new int[to - from];
        for (int i = from; i < to; i++) {
            StorageRow row = rows.get(i);
            order[i - from] = row.fluid != null ? 1 : 0;
            // The page is copied here and only here: the rows above are references into AE2's own storage lists, and a
            // click that mutated one of them in place would write through to the network's accounting.
            if (row.fluid != null) fluidView.add(row.fluid.copy());
            else itemView.add(row.item.copy());
        }
        NBTTagList itemTags = new NBTTagList();
        for (IAEItemStack stack : itemView) { NBTTagCompound value = new NBTTagCompound(); stack.writeToNBT(value); itemTags.appendTag(value); }
        tag.setIntArray("order", order);
        tag.setInteger("itemTypes", items.size());
        int pageCount = Math.max(1, (rows.size() + STORAGE_PAGE_SIZE - 1) / STORAGE_PAGE_SIZE);
        tag.setInteger("itemPages", pageCount);
        tag.setTag("items", itemTags);
        // Craft flow: which visible stacks a pattern can produce, taken from AE2's own storage flag (:craftable) and
        // not from canEmitFor. The permission gate stays, so a player without CRAFT is never offered the amount panel;
        // the chat hint distinguishes that case from a missing pattern (:craftDenial).
        int[] craftFlags = new int[itemView.size()];
        for (int i = 0; i < craftFlags.length; i++)
            craftFlags[i] = mayCraft && craftable(itemView.get(i), craftGrid) ? 1 : 0;
        tag.setIntArray("craftable", craftFlags);
        // Which of the visible rows are on the player's shortlist, so the grid can mark them without a second lookup.
        int[] pinFlags = new int[itemView.size()];
        for (int i = 0; i < pinFlags.length; i++) pinFlags[i] = pinned.contains(itemView.get(i)) ? 1 : 0;
        tag.setIntArray("pinned", pinFlags);
        // "Items only" suppresses the fluid list and "fluids only" the item list above; the two are one merged area now,
        // so both ship the same page count and the fluid rows of this page are simply the ones the order array marks.
        NBTTagList fluidTags = new NBTTagList();
        for (IAEFluidStack stack : fluidView) { NBTTagCompound value = new NBTTagCompound(); stack.writeToNBT(value); fluidTags.appendTag(value); }
        tag.setTag("fluids", fluidTags);
        tag.setInteger("fluidTypes", fluids.size());
        tag.setInteger("fluidPages", pageCount);
        if (buildable) {
            // P2-B2: one enumeration feeds both readers - the page the browser shows, which is filtered by the display
            // switch, and the mapping board, which resolves against the whole list so a hidden interface is not
            // reported as a vanished one.
            List<InterfaceRef> all = collectInterfaces(node);
            interfaces.addAll(visibleInterfaces(all, node));
            mapBoardTag(tag, all);
            // P2-CD: the ordinal is re-resolved from the identity the selection carries, so the display switch can
            // rebuild this list without the selection landing on a different interface (:keepSelection).
            keepSelection();
            InterfaceRef current = selected();
            IInventory patterns = current == null ? null : current.patterns();
            int total = patterns == null ? 0 : patterns.getSizeInventory();
            boolean chamber = current != null && current.dynamicRows();
            int lastPage = total <= 0 ? 0 : (total - 1) / INTERFACE_PAGE_SIZE;
            interfacePage = Math.max(0, Math.min(Math.min(interfacePages() - 1, lastPage), interfacePage));
            NBTTagList patternTags = new NBTTagList();
            for (int i = 0; i < INTERFACE_PAGE_SIZE; i++) {
                int slot = interfacePage * INTERFACE_PAGE_SIZE + i;
                if (chamber && slot >= total) break;
                patternTags.appendTag(itemTag(patterns == null || slot >= total ? null : patterns.getStackInSlot(slot)));
            }
            tag.setTag("patterns", patternTags);
            tag.setBoolean("interfaceDynamic", chamber);
            // P2-B2: which cache cells came from an ambiguity staging. 36 cells fit one long, so the badge costs a word
            // of the snapshot instead of a tag per cell.
            long stagedMask = 0L;
            for (int i = 0; i < CACHE_SIZE; i++) if (staged[i] != null) stagedMask |= 1L << i;
            tag.setLong("cacheStaged", stagedMask);
            NBTTagList summary = new NBTTagList();
            long chamberFold = 0;
            for (InterfaceRef ref : interfaces) {
                NBTTagCompound value = new NBTTagCompound();
                value.setInteger("x", ref.x); value.setInteger("y", ref.y); value.setInteger("z", ref.z);
                // Dimension and facing are what a locator needs: x/y/z alone cannot address a part, and the same
                // coordinate in another dimension is a different interface (a wireless terminal sees both).
                value.setInteger("dim", ref.dim); value.setByte("side", (byte) ref.side);
                value.setString("name", ref.name);
                IInventory inventory = ref.patterns();
                value.setInteger("patterns", inventory == null ? 0 : inventory.getSizeInventory());
                if (ref.dynamicRows()) {
                    chamberFold = 31 * chamberFold + ref.patternRevision;
                    chamberFold = 31 * chamberFold + System.identityHashCode(ref.viewable);
                }
                summary.appendTag(value);
            }
            if (chamberFold != chamberSignature) {
                sweepStale = true;
                searchDirty = true;
                chamberSignature = chamberFold;
            }
            tag.setTag("interfaces", summary);
        }
        // W48: the network view block. Mode, queries and progress travel even without BUILD; the rows need the list.
        searchTag(tag, buildable);
        // Only the visible ghost page travels: 64 inputs and 32 outputs instead of all 384 slots.
        inputPage = clampPage(inputPage); outputPage = clampPage(outputPage, OUTPUT_PAGE_COUNT);
        NBTTagList ghosts = new NBTTagList();
        for (int i = 0; i < INPUT_PAGE_SIZE; i++) ghosts.appendTag(itemTag(persistent.getStackInSlot(INPUT_START + inputPage * INPUT_PAGE_SIZE + i)));
        tag.setTag("ghosts", ghosts);
        // W58: the NC region, all NC_SIZE cells and not a page of it - it is one row, so it always travels whole and
        // the encoder panel can draw it without a page of its own.
        NBTTagList ncGhosts = new NBTTagList();
        for (int i = 0; i < NC_SIZE; i++) ncGhosts.appendTag(itemTag(persistent.getStackInSlot(NC_START + i)));
        tag.setTag("ncGhosts", ncGhosts);
        NBTTagList outputGhosts = new NBTTagList();
        for (int i = 0; i < OUTPUT_PAGE_SIZE; i++) outputGhosts.appendTag(itemTag(persistent.getStackInSlot(OUTPUT_START + outputPage * OUTPUT_PAGE_SIZE + i)));
        tag.setTag("outputGhosts", outputGhosts);
        // One byte per visible encoder cell, in the same order as the two lists above: the encoder column paints it as a
        // wash under the cell so a recipe can be read at a glance - what the network already holds, what it can build,
        // and what has to be fetched by hand. Server owned like every other field of this snapshot. Without EXTRACT the
        // storage list was never read, and "not readable" must not be painted as "missing": the array then says nothing.
        tag.setByteArray("ghostState", readable ? ghostStates(stock, fluidStock) : new byte[0]);
        // Change detector of the view: a cheap 64 bit fold instead of the serialised string this used to build.
        //
        // The old form copied every row, wrote it to a fresh NBT compound and appended its toString - two allocations and
        // a deep serialisation per item and per fluid, twice a second, for a value that is only ever compared against
        // itself. The fold below reads the same fields that made the string differ (item identity, damage, the amount,
        // the tag object and the craftable flag) at a few nanoseconds per row.
        //
        // It is a hash, not an equality test, so two different views can collide - which costs one dropped version bump
        // and therefore one missing snapshot delta for that tick. The fields are chosen so that every change a player can
        // cause moves the fold: an amount change, an item appearing or leaving, a pattern being added or removed, a page
        // move. Equal-content tags in different objects fold differently, so that case only ever over-refreshes.
        viewRows = itemView.size() * 1024 + fluidView.size();
        long fold = 1125899906842597L;
        for (IAEItemStack stack : itemView) fold = 31 * fold + viewHash(stack);
        fold = 31 * fold + 0x5f5f666c75696473L; // "/fluids/"
        for (IAEFluidStack stack : fluidView) {
            net.minecraftforge.fluids.FluidStack fluid = stack.getFluidStack();
            fold = 31 * fold + (fluid == null || fluid.getFluid() == null ? 0 : fluid.getFluid().getName().hashCode());
            fold = 31 * fold + stack.getStackSize();
            fold = 31 * fold + (fluid == null || fluid.tag == null ? 0 : System.identityHashCode(fluid.tag));
        }
        fold = 31 * fold + tag.getTagList("interfaces", 10).toString().hashCode();
        fold = 31 * fold + interfaceIndex;
        fold = 31 * fold + interfacePage;
        fold = 31 * fold + chamberSignature;
        if (fold != viewIdentity || ++viewRows != viewIdentityRows) { version++; }
        viewIdentity = fold;
        viewIdentityRows = viewRows;
        tag.setInteger("version", version); tag.setInteger("itemPage", itemPage); tag.setInteger("fluidPage", itemPage);
        tag.setInteger("interfaceIndex", interfaceIndex); tag.setInteger("interfacePages", interfacePages());
        tag.setInteger("interfacePage", interfacePage); tag.setInteger("inputPage", inputPage); tag.setInteger("outputPage", outputPage);
        // W59: the cache page and its count are the server's, like the two above; the five management switches travel
        // back so a button can only ever show the value the server holds, and every panel reads the same five fields.
        cachePage = Math.max(0, Math.min(CACHE_PAGES - 1, cachePage));
        tag.setInteger("cachePage", cachePage);
        tag.setInteger("cachePages", CACHE_PAGES);
        for (int i = 0; i < SETTING_KEYS.length; i++) tag.setInteger(SETTING_KEYS[i], setting(i));
        // P2-E: the cell the last Shift+wheel cycle wrote and its alternatives - the index and the real count for the
        // "3/7" label, plus the first SHIP_MAX entries so the hover line can name the entry the cell holds now. Only one
        // cell ever travels, and only after a cycle: the snapshot budget is shared with everything else.
        tag.setInteger("cycleSlot", cycleSlot);
        tag.setInteger("cycleIndex", cycleIndex);
        tag.setInteger("cycleCount", cycleCount);
        tag.setString("cycleList", cycleList);
        // P2-CD: the two attribute flags of the editor travel back so the two radio dots can show the value the next
        // encoded pattern will carry. They are the encoder's own state (decoded from slot 10 and written back by
        // :encode), not a sixth copy of a switch: nothing here is written to the host.
        tag.setBoolean("substitute", substitute);
        tag.setBoolean("beSubstitute", beSubstitute);
        // AE2/AE2FC alignment: which of the two encode buttons was used last. The tool buttons of the column (rotate,
        // ratio) only mean something for a processing pattern, and the reference mods show or hide theirs on exactly that
        // answer (FCGuiEncodeTerminal:140-152). Read only: the mode is decided by :encode and never by the client.
        tag.setInteger("encodeMode", lastEncodeMode);
        // P2-B2: without BUILD the board cannot be resolved into anything to read, but the map is not empty either, so
        // the count travels alone and the board says "not readable" instead of "no mappings".
        if (!buildable) mapBoardTag(tag, null);
        // The board's key field is mirrored back so a resize rebuilds the widget with the text it had, the way the
        // three W48 query fields are restored from q0..q2.
        tag.setString("mapKey", mapKey);
        // The three view preferences travel back, so the buttons can show the state the server actually holds.
        tag.setInteger("sortBy", sortBy); tag.setInteger("sortDir", sortDir); tag.setInteger("typeFilter", typeFilter);
        tag.setBoolean("fluidsEnabled", AEIntegration.fluids());
        // The essentia view is dark without Thaumic Energistics, and saying so is the difference between "empty network"
        // and "this mod is not installed".
        tag.setBoolean("essentiaEnabled", AEIntegration.essentia());
        tag.setBoolean("online", online); tag.setBoolean("readable", readable);
        tag.setInteger("craftState", pendingConfirm == null ? CraftConfirm.STATE_NONE : pendingConfirm.state);
        // P2-F: the mode of the one panel, decided here and nowhere else. An order wins: the confirm face is the one the
        // player has to answer, so it is also the one that closes when it settles (every settle path drops pendingConfirm).
        int panelMode = pendingConfirm != null ? PANEL_CONFIRM : statusView ? PANEL_STATUS : PANEL_NONE;
        tag.setInteger("panelMode", panelMode);
        // The missing list is the panel's second face: it drives the bookmark button when it has entries and the
        // pattern optimizer when it does not. It is measured against the live storage grid on every snapshot, so what
        // the player sees is the network as it is now and not as it was when the job was calculated.
        if (pendingConfirm != null && pendingConfirm.state == CraftConfirm.STATE_CONFIRM) {
            NBTTagCompound craft = pendingConfirm.snapshot();
            PlanIndex index = planIndex(pendingConfirm);
            Missing missing = missingOf(index);
            // The rows are capped, the counts are not: the panel header says "missing 37 kinds, 520 total" even when the
            // bookmark button can only carry MISSING_CAP of them.
            craft.setTag("missing", missingTag(missing.rows));
            craft.setInteger("missingKinds", missing.kinds);
            craft.setLong("missingTotal", missing.total);
            craft.setTag("pages", pagesTag(index));
            tag.setTag("craft", craft);
        } else if (pendingConfirm == null) {
            // Every settle path ends here, so the plan walk is released together with the order it belongs to.
            plan = null;
        }
        // P2-F: the craft block above is the confirm face only. The status face is built only while it is the one on
        // screen, from the crafting grid this snapshot already resolved (:3458), so a terminal that never opens it pays
        // nothing - and the numbers are the grid's, never a client side estimate.
        if (panelMode == PANEL_STATUS) tag.setTag("status", statusTag(craftGrid, mayCraft));
        // The alert strip travels with every snapshot, panel or not: the terminal itself shows the newest row as a
        // plate, and a panel that is opened later starts from the rows the ring already holds.
        tag.setTag("notices", noticesTag());
        tag.setInteger("fluidClickAck", fluidClickAck);
        tag.setInteger("window", windowId);
        // Measured on the finished tag, right before the send: the budget applies to what actually travels. The last
        // resort of the chain returns a freshly built header compound, so what is sent is always what was measured.
        tag = fitSnapshot(tag);
        AENetwork.channel.sendTo(new AENetwork.Snapshot(tag), (EntityPlayerMP) player);
    }

    /**
     * P2-CD: the one writer of the selection. The ordinal and the identity are set together, so no path can leave the
     * two disagreeing - which is exactly what made a display switch move the selection onto another interface: the
     * ordinal was kept and the list it indexed was rebuilt around it.
     */
    private void select(int index) {
        interfaceIndex = interfaces.isEmpty() ? 0 : Math.max(0, Math.min(interfaces.size() - 1, index));
        selectionKey = interfaces.isEmpty() ? "" : interfaces.get(interfaceIndex).key();
    }

    /**
     * P2-CD: keeps the selected interface across a rebuild of {@link #interfaces}, by identity and not by position.
     *
     * <p>The list is rebuilt on every snapshot from {@link #visibleInterfaces}, so the display switch, an interface
     * leaving the grid or one merely becoming unreadable all move the ordinals. A selection that followed its ordinal
     * would then name a different interface, and the next delivery would go to that one - the failure this exists to
     * stop. When the selected interface is no longer in the list the selection falls back to the first row, the page
     * returns to its first page (the old page number belongs to a machine that is gone) and the player is told once:
     * the fallback rewrites {@link #selectionKey}, so the same loss cannot be reported twice.</p>
     */
    private void keepSelection() {
        if (interfaces.isEmpty()) {
            interfaceIndex = 0;
            selectionKey = "";
            return;
        }
        for (int i = 0; i < interfaces.size(); i++) {
            if (!interfaces.get(i).key().equals(selectionKey)) continue;
            interfaceIndex = i;
            return;
        }
        boolean lost = !selectionKey.isEmpty();
        interfaceIndex = 0;
        selectionKey = interfaces.get(0).key();
        interfacePage = 0;
        if (lost) player.addChatMessage(new ChatComponentTranslation("pe.ae.select_lost"));
    }

    private InterfaceRef selected() {
        return interfaces.isEmpty() ? null : interfaces.get(Math.max(0, Math.min(interfaces.size() - 1, interfaceIndex)));
    }

    private int interfacePages() {
        InterfaceRef ref = selected();
        IInventory patterns = ref == null ? null : ref.patterns();
        return patterns == null ? 1
                : Math.max(1, (patterns.getSizeInventory() + INTERFACE_PAGE_SIZE - 1) / INTERFACE_PAGE_SIZE);
    }

    /**
     * Interface at an ordinal of the last snapshot. An out of range index answers null instead of being clamped: a
     * click that names one interface must never silently address its neighbour.
     */
    private InterfaceRef interfaceAt(int index) {
        return index < 0 || index >= interfaces.size() ? null : interfaces.get(index);
    }

    /**
     * W48: one action of the network view. The text is eight NUL separated segments (mode, the three queries, the three
     * filters, the page) and a text that does not have exactly eight of them is dropped as a whole: every field below is
     * clamped on its own, so a half parsed packet could otherwise leave the view in a state none of its buttons steps
     * out of. The index is the ordinal the click selected, or -1 for "keep the selection".
     */
    private void applySearch(int selection, String text) {
        String[] parts = text == null ? new String[0] : text.split(String.valueOf(ACTION_SEPARATOR), -1);
        if (parts.length != 8) return;
        int mode = choice(parts[0], 0, 1, searchMode);
        String name = queryText(parts[1]), inputs = queryText(parts[2]), outputs = queryText(parts[3]);
        // Parts 4 and 5 are the two filters the panel offers; part 6 is reserved for the third one, which has no rule
        // here because AE2 keeps no relation between an interface and a molecular assembler (see InterfacePanel).
        int filter = (choice(parts[4], 0, 1, 0) != 0 ? SEARCH_FILTER_EMPTY : 0)
                | (choice(parts[5], 0, 1, 0) != 0 ? SEARCH_FILTER_BROKEN : 0);
        boolean view = mode != searchMode || filter != searchFilter
                || !name.equals(searchQuery[0]) || !inputs.equals(searchQuery[1]) || !outputs.equals(searchQuery[2]);
        searchMode = mode;
        searchFilter = filter;
        searchPage = Math.max(0, choice(parts[7], 0, Integer.MAX_VALUE, 0));
        searchQuery[0] = name;
        searchQuery[1] = inputs;
        searchQuery[2] = outputs;
        // The ordinal is resolved against the list the clicking client drew, exactly like rename, multiply and teleport
        // do with their own index; out of range is clamped instead of addressing the neighbour of a vanished interface.
        if (selection >= 0 && !interfaces.isEmpty()) select(selection);
        if (view) {
            searchDirty = true;
            // Opening the view or changing what it asks for starts a sweep from the next tick on: the cooldown of a
            // finished one is skipped, while paging through an unchanged query keeps the index it already has.
            if (searchMode == 1) sweepStale = true;
        }
    }

    /** One query as it is stored and matched: capped, and without the separator the names of one side are joined by. */
    private static String queryText(String text) {
        if (text == null) return "";
        String value = text.length() > SEARCH_TEXT_MAX ? text.substring(0, SEARCH_TEXT_MAX) : text;
        return value.indexOf(NAME_SEPARATOR) < 0 ? value : value.replace(NAME_SEPARATOR, ' ');
    }

    /** True while the network view is open; the sweep only runs for it and stops as soon as it is closed again. */
    private boolean indexActive() {
        return searchMode == 1;
    }

    /** True when this view cannot answer without a pattern summary: an input or output query, or one of the filters. */
    private boolean needsDigest() {
        return searchMode == 1
                && (!searchQuery[1].isEmpty() || !searchQuery[2].isEmpty() || searchFilter != 0);
    }

    /**
     * W48: one tick of the incremental pattern index - the only place a summary is built, and the reason this view
     * cannot stall the server.
     *
     * <p>The sweep walks the interfaces in the browser's own order and asks each of them for its cheap signature
     * ({@link #digestFor}); only a changed signature or a missing entry starts the decode of that interface's patterns,
     * and a decode is handed back to the next tick as soon as {@link #INDEX_PATTERNS_PER_TICK} slots or
     * {@link #INDEX_CHECKS_PER_TICK} interfaces are spent. A finished sweep is repeated after
     * {@link #INDEX_REFRESH_TICKS} ticks, which is what catches writes of other players and other mods; nothing at all
     * runs while the view is closed, so the selector keeps its old cost.</p>
     */
    private void tickInterfaceIndex() {
        if (!indexActive() || !permission(SecurityPermissions.BUILD)) {
            // The cursor is dropped, the summaries are kept: their signature decides whether they are still current.
            sweep.clear();
            sweepAt = 0;
            building = null;
            return;
        }
        if (building == null && sweepAt >= sweep.size()) {
            if (!sweep.isEmpty()) {
                sweepFinishedAt = ticks;
                sweepSize = sweep.size();
                sweep.clear();
                sweepAt = 0;
            }
            boolean idle = !sweepStale && sweepSize == interfaces.size()
                    && ticks - sweepFinishedAt < INDEX_REFRESH_TICKS;
            if (idle || !startSweep()) return;
        }
        int checks = INDEX_CHECKS_PER_TICK, decodes = INDEX_PATTERNS_PER_TICK;
        while (checks > 0 && decodes > 0) {
            if (building == null) {
                if (sweepAt >= sweep.size()) break;
                InterfaceRef ref = sweep.get(sweepAt++);
                if (ref.dynamicRows() && !liveChamber(ref)) {
                    digests.remove(ref.key());
                    searchDirty = true;
                } else building = digestFor(ref);
                checks--;
                continue;
            }
            InterfaceRef ref = sweep.get(sweepAt - 1);
            if (ref.dynamicRows() && !liveChamber(ref)) {
                digests.remove(ref.key());
                building = null;
                searchDirty = true;
                continue;
            }
            decodes -= digestStep(building, decodes);
            if (building.ready) {
                building = null;
                searchDirty = true;
            }
        }
    }

    private boolean liveChamber(InterfaceRef ref) {
        IGridNode node = node();
        return ref.attached() && ref.onGrid(node == null ? null : node.getGrid())
                && ref.patternRevision == ref.viewable.pe$terminalPatternRevision();
    }

    /** Refills the sweep with the interfaces of the current list, in the browser's own order, up to the index cap. */
    private boolean startSweep() {
        sweep.clear();
        int limit = Math.min(interfaces.size(), INDEX_INTERFACE_CAP);
        for (int i = 0; i < limit; i++) sweep.add(interfaces.get(i));
        sweepAt = 0;
        sweepStale = false;
        return !sweep.isEmpty();
    }

    /**
     * W48: the summary of one interface, or null when the cached one is still current.
     *
     * <p>The signature is the number of occupied slots plus the identity hash of every stack in them: one slot read and
     * one hash per occupied slot, and not a single pattern decoded. AE2 writes a pattern slot by replacing the stack
     * (DualityInterface, AppEngInternalInventory), so swapping a full slot for another full slot - which a count alone
     * would miss - moves the signature as well. Known gaps: a stack whose NBT is edited in place (AE2 replaces those
     * too), an identity hash that happens to collide, and a slot swapped out and back between two sweeps. The re-sweep
     * of {@link #INDEX_REFRESH_TICKS} bounds the first two; the third only makes a summary fresher than the truth,
     * never a stale answer to a query asked later.</p>
     */
    private Digest digestFor(InterfaceRef ref) {
        IInventory inventory = ref.patterns();
        if (inventory == null) return null;
        int slots = inventory.getSizeInventory();
        int count = 0, signature = 1;
        for (int slot = 0; slot < slots; slot++) {
            ItemStack stack = inventory.getStackInSlot(slot);
            if (stack == null) continue;
            count++;
            signature = signature * 31 + System.identityHashCode(stack);
        }
        Digest cached = digests.get(ref.key());
        if (cached != null && cached.ready && cached.slots == slots && cached.signature == signature) return null;
        // The cap is on the map, so it is the number of interfaces this terminal is willing to summarise at all.
        if (cached == null && digests.size() >= INDEX_INTERFACE_CAP) return null;
        Digest digest = new Digest(slots, count, signature, inventory, ref.hostWorld());
        digests.put(ref.key(), digest);
        return digest;
    }

    /**
     * W48: fills one summary with at most {@code budget} pattern slots and answers how many it consumed. An empty slot
     * costs one as well, so the bound covers the scan and not only the decode.
     */
    private int digestStep(Digest digest, int budget) {
        IInventory inventory = digest.inventory;
        int used = 0;
        while (inventory != null && digest.at < digest.slots && used < budget
                && digest.filled < digest.inputs.length) {
            ItemStack stack = inventory.getStackInSlot(digest.at++);
            used++;
            if (stack == null) continue;
            decode(digest, stack);
            digest.filled++;
        }
        if (digest.at >= digest.slots || digest.filled >= digest.inputs.length) {
            digest.ready = true;
            digest.inventory = null;
            digest.world = null;
        }
        return used;
    }

    /**
     * W48: one pattern slot into the summary. "Broken" is AE2's own test for an interface pattern
     * (GuiInterfaceTerminal:979-1000): a slot without a tag, or one whose details do not decode, is a broken recipe -
     * {@link ICraftingPatternItem#getPatternForItem} builds the very PatternHelper that test builds and answers null
     * when the construction throws (ItemEncodedPattern:188-194). A slot holding anything else cannot be run either and
     * is counted with them. This is the expensive half of the class, so it only ever runs inside the sweep.
     */
    private static void decode(Digest digest, ItemStack stack) {
        int index = digest.filled;
        digest.inputs[index] = "";
        digest.outputs[index] = "";
        if (!stack.hasTagCompound() || !(stack.getItem() instanceof ICraftingPatternItem)) {
            digest.broken++;
            return;
        }
        ICraftingPatternDetails details;
        try {
            details = ((ICraftingPatternItem) stack.getItem()).getPatternForItem(stack, digest.world);
        } catch (Throwable failed) {
            // A foreign pattern item may throw instead of answering null (PatternHelper:59, :85, :111, :124, :136).
            details = null;
        }
        if (details == null) {
            digest.broken++;
            return;
        }
        digest.inputs[index] = names(details.getCondensedInputs());
        digest.outputs[index] = names(details.getCondensedOutputs());
    }

    /**
     * W48: the display names of one pattern side, joined by {@link #NAME_SEPARATOR}. Matching that one string against a
     * query is the same test as matching every name, because a stored query never contains the separator; it costs one
     * string per pattern instead of an array. The names come from the source the storage search uses as well
     * ({@link ItemStack#getDisplayName}, :1991).
     */
    private static String names(IAEItemStack[] stacks) {
        if (stacks == null) return "";
        StringBuilder text = new StringBuilder();
        for (int i = 0, kept = 0; i < stacks.length && kept < INDEX_NAME_CAP; i++) {
            ItemStack view = stacks[i] == null ? null : stacks[i].getItemStack();
            String name = view == null ? null : view.getDisplayName();
            if (name == null || name.isEmpty()) continue;
            if (kept++ > 0) text.append(NAME_SEPARATOR);
            text.append(name);
        }
        return text.toString();
    }

    /**
     * W48: the network view block of the snapshot. Only the visible page travels - at most {@link #SEARCH_PAGE_SIZE}
     * rows of five numbers and a name - while the counts beside it describe the whole filtered list, so the client can
     * page without ever receiving that list. These rows are the first thing the degradation chain of
     * {@link #fitSnapshot} drops.
     */
    private void searchTag(NBTTagCompound tag, boolean buildable) {
        NBTTagCompound data = new NBTTagCompound();
        data.setByte("on", (byte) (searchMode == 1 ? 1 : 0));
        data.setByte("flags", (byte) searchFilter);
        data.setString("q0", searchQuery[0]);
        data.setString("q1", searchQuery[1]);
        data.setString("q2", searchQuery[2]);
        data.setByte("busy", (byte) (building != null || sweepAt < sweep.size() ? 1 : 0));
        NBTTagList rows = new NBTTagList();
        data.setTag("rows", rows);
        data.setInteger("page", 0);
        data.setInteger("pages", 1);
        data.setInteger("total", 0);
        data.setInteger("done", 0);
        data.setInteger("count", 0);
        if (searchMode != 1 || !buildable) {
            // A view that is closed needs no result list; the counters go with it instead of keeping a stale page.
            searchDone = 0;
            searchCount = 0;
            searchTotal = 0;
            searchPages = 1;
            searchPage = 0;
            searchHits.clear();
            searchDirty = true;
            tag.setTag("search", data);
            return;
        }
        IGridNode node = node();
        IGrid grid = node == null ? null : node.getGrid();
        int fingerprint = fingerprint();
        if (fingerprint != searchFingerprint) {
            searchFingerprint = fingerprint;
            searchDirty = true;
        }
        if (searchDirty) rebuildHits();
        searchDirty = false;
        searchPages = Math.max(1, (searchTotal + SEARCH_PAGE_SIZE - 1) / SEARCH_PAGE_SIZE);
        searchPage = Math.max(0, Math.min(searchPages - 1, searchPage));
        data.setInteger("page", searchPage);
        data.setInteger("pages", searchPages);
        data.setInteger("total", searchTotal);
        data.setInteger("done", searchDone);
        data.setInteger("count", searchCount);
        int end = Math.min(searchHits.size(), (searchPage + 1) * SEARCH_PAGE_SIZE);
        for (int i = searchPage * SEARCH_PAGE_SIZE; i < end; i++) rows.appendTag(row(searchHits.get(i), grid));
        tag.setTag("search", data);
    }

    /**
     * W48: filters the interface list once per change of the queries, of the summaries or of the list itself, and keeps
     * the ordinals it keeps. Rebuilding this per snapshot would run one NECh (pinyin) match per indexed pattern every
     * ten ticks; the fingerprint in {@link #searchTag} is what holds a settled view at one pass over the interfaces.
     */
    private void rebuildHits() {
        searchHits.clear();
        int done = 0;
        int limit = Math.min(interfaces.size(), INDEX_INTERFACE_CAP);
        boolean asked = needsDigest();
        // P2-B2: which side of a pattern the two queries are matched against, read once per rebuild instead of once
        // per pattern - a host read per pattern slot would be the same per ten ticks cost as the whole enumeration.
        int queryMode = setting(SW_SEARCH);
        for (int i = 0; i < interfaces.size(); i++) {
            InterfaceRef ref = interfaces.get(i);
            Digest summary = i < limit ? digests.get(ref.key()) : null;
            boolean ready = summary != null && summary.ready;
            if (i < limit && ready) done++;
            if (!NeCharBridge.matches(ref.name, searchQuery[0])) continue;
            if (!ready) {
                // State 1 is "no summary yet": the name is a hit, the pattern count is unknown, and the client says
                // so instead of showing a zero that would read as a miss.
                searchHits.add(new int[] {i, 0, i < limit ? 1 : 2});
                continue;
            }
            if (!passesFilters(summary)) continue;
            int matched = matchingPatterns(summary, queryMode);
            if (asked && matched == 0) continue;
            searchHits.add(new int[] {i, matched, 0});
        }
        searchDone = done;
        searchCount = interfaces.size();
        searchTotal = searchHits.size();
    }

    /** W48: the interface level filters. A filter fails the whole interface, a query only its patterns. */
    private boolean passesFilters(Digest digest) {
        if ((searchFilter & SEARCH_FILTER_EMPTY) != 0 && digest.empty() == 0) return false;
        return (searchFilter & SEARCH_FILTER_BROKEN) == 0 || digest.broken > 0;
    }

    /**
     * W48: patterns of one interface that match both queries, which are ANDed; each one is a {@link NeCharBridge}
     * match, so a pinyin query works the same way the storage search does. Without a query every pattern counts.
     */
    private int matchingPatterns(Digest digest, int mode) {
        // P2-B2: the search switch decides which of the two queries a row is matched by. Both fields stay on screen
        // (the layout did not move); the one the switch silences simply matches everything, so "outputs only" no longer
        // filters by an input query the player typed for a different purpose, and both default shapes are unchanged.
        boolean byInputs = mode != SEARCH_OUTPUT, byOutputs = mode != SEARCH_INPUT;
        String inputs = byInputs ? searchQuery[1] : "", outputs = byOutputs ? searchQuery[2] : "";
        if (inputs.isEmpty() && outputs.isEmpty()) return digest.filled;
        int matched = 0;
        for (int i = 0; i < digest.filled; i++)
            if (NeCharBridge.matches(digest.inputs[i], inputs)
                    && NeCharBridge.matches(digest.outputs[i], outputs)) matched++;
        return matched;
    }

    /** W48: cheap change detector of the interface list - its size and one hash per position. */
    private int fingerprint() {
        int value = interfaces.size();
        for (InterfaceRef ref : interfaces) value = value * 31 + ref.key().hashCode();
        return value;
    }

    /** W48: one result row - ordinal, position, label, matching patterns, state and the live "usable" test. */
    private NBTTagCompound row(int[] hit, IGrid grid) {
        InterfaceRef ref = interfaces.get(hit[0]);
        NBTTagCompound value = new NBTTagCompound();
        value.setInteger("i", hit[0]);
        value.setInteger("x", ref.x);
        value.setInteger("y", ref.y);
        value.setInteger("z", ref.z);
        value.setInteger("dim", ref.dim);
        value.setString("n", ref.name);
        value.setInteger("h", hit[1]);
        value.setByte("s", (byte) hit[2]);
        // The same live re-check the pattern actions run before they write (InterfaceRef.usable): still attached,
        // still on this grid, BUILD still allowed. Asked for the shipped page only, because it touches the world.
        value.setByte("u", (byte) (ref.usable(grid, player) ? 1 : 0));
        return value;
    }

    /**
     * W48: the summary of one interface. Two joined name strings per pattern plus the numbers the filters need; the
     * inventory and the world are held only while the sweep fills it, so a ready entry retains no item stack at all.
     */
    private static final class Digest {

        final int slots, count, signature;
        final String[] inputs, outputs;
        int filled, broken, at;
        boolean ready;
        IInventory inventory;
        World world;

        Digest(int slots, int count, int signature, IInventory inventory, World world) {
            this.slots = slots;
            this.count = count;
            this.signature = signature;
            this.inventory = inventory;
            this.world = world;
            this.inputs = new String[Math.min(count, INDEX_PATTERN_CAP)];
            this.outputs = new String[this.inputs.length];
        }

        /** Pattern slots that hold nothing: the "free slot" filter. */
        int empty() {
            return Math.max(0, slots - count);
        }
    }

    /**
     * W43 feature 1: a new label for one interface of the browser.
     *
     * <p>The name lives on the host, not in this container: the block form keeps it in the tile (AEBaseTile:447-454,
     * where "named" means a name of more than zero characters) and the part form in the display name of the part item
     * stack (AEBasePart:167-188), which also marks the host for save (AEBasePart:163-165). Both forms are
     * {@link ICustomNameObject}; AE2FC's dual interface extends either of them and therefore takes the same two paths,
     * and a host of any other kind is left alone instead of being force cast.</p>
     *
     * <p>A blank request returns before anything is written. The part form tests {@code hasDisplayName()}
     * (AEBasePart:186-188), which an empty string already satisfies, so a blank rename would leave a part that shows
     * nothing where it used to show its own item name, and the world would keep that trace.</p>
     *
     * <p>The index addresses the list of the last snapshot, which is the list the clicking client drew. Whether that
     * interface is still attached, still on this grid and still writable is re-checked on the ref itself
     * ({@link InterfaceRef#usable}).</p>
     */
    private void renameInterface(int index, String text) {
        if (!permission(SecurityPermissions.BUILD)) return;
        String name = text == null ? "" : text.trim();
        if (name.isEmpty()) return;
        if (name.length() > NAME_MAX) name = name.substring(0, NAME_MAX);
        IGridNode node = node();
        InterfaceRef ref = interfaceAt(index);
        if (ref == null || !ref.usable(node == null ? null : node.getGrid(), player)) return;
        ref.rename(name);
        // W48: the row label is part of what the name query matches, so the filtered list is stale from here.
        searchDirty = true;
    }

    /**
     * W43 feature 2: one bit shift over every pattern slot of a single interface, which is AE2's own optimizer rule
     * (ContainerOptimizePatterns:125-178) minus the "exactly one pattern produces the item" test - that one belongs to
     * the plan driven flow and means nothing when the player picked the interface himself.
     *
     * <p>Skipped are work bench patterns ({@code isCraftable()}, ICraftingPatternDetails:44-46: a work bench pattern has
     * no amounts to shift), slots that hold no encoded pattern, patterns without a tag or without a detail, and
     * patterns with an entry of amount zero - on those both bit counters of the helper walk zero bits forever
     * (PatternMultiplierHelper:14-39, :41-66). Empty slots are not counted as skipped: the report is about patterns the
     * player expected to be touched.</p>
     *
     * <p>The requested count is signed and capped by the pattern's own headroom:
     * {@link PatternMultiplierHelper#getMaxBitMultiplier} and {@link PatternMultiplierHelper#getMaxBitDivider} answer the
     * largest shift that keeps every entry of that pattern inside an int (or a long, for the ae2fc "Cnt" tag),
     * {@link #BITS_MAX} is only the sanity bound of the request itself. Two patterns of one interface can therefore end
     * up with different shifts.</p>
     *
     * <p>The whole batch runs inside {@link CraftingGridCache#pauseRebuilds()} with the unpause in a finally. That
     * counter is static (CraftingGridCache:117, :215-228), so a pause that is never released stops the pattern cache of
     * the whole server from rebuilding again - the reason AE2 wraps its own batch the same way, and a stronger one here,
     * because nothing about one bad pattern may escape with the counter still raised.</p>
     */
    private void multiplyPatterns(int index, String text) {
        if (!permission(SecurityPermissions.BUILD)) return;
        int bits = signedBits(text);
        if (bits == 0) return;
        IGridNode node = node();
        IGrid grid = node == null ? null : node.getGrid();
        InterfaceRef ref = interfaceAt(index);
        if (grid == null || ref == null || !ref.usable(grid, player)
                || (ref.dynamicRows() && !ref.viewable.allowsPatternOptimization())) return;
        IInventory patterns = ref.patterns();
        if (patterns == null) return;
        int done = 0, skipped = 0;
        CraftingGridCache.pauseRebuilds();
        try {
            // The size is asked for, never assumed: the paged interface tiers change it.
            for (int slot = 0; slot < patterns.getSizeInventory(); slot++) {
                ItemStack stack = patterns.getStackInSlot(slot);
                if (stack == null) continue;
                if (!stack.hasTagCompound() || !(stack.getItem() instanceof ICraftingPatternItem)) {
                    skipped++;
                    continue;
                }
                ICraftingPatternDetails details = ((ICraftingPatternItem) stack.getItem())
                        .getPatternForItem(stack, player.worldObj);
                if (details == null || details.isCraftable() || !shiftable(details)) {
                    skipped++;
                    continue;
                }
                int headroom = bits > 0 ? PatternMultiplierHelper.getMaxBitMultiplier(details)
                        : PatternMultiplierHelper.getMaxBitDivider(details);
                int applied = (bits > 0 ? 1 : -1) * Math.min(Math.abs(bits), headroom);
                if (applied == 0) {
                    skipped++;
                    continue;
                }
                ItemStack modified = stack.copy();
                PatternMultiplierHelper.applyModification(modified, applied);
                patterns.setInventorySlotContents(slot, modified);
                done++;
            }
        } finally {
            CraftingGridCache.unpauseRebuilds();
        }
        if (done > 0) {
            ref.host.markDirty();
            // W48: every pattern of this interface carries a different amount now, so its summary has to be rebuilt.
            sweepStale = true;
        }
        // The report is a notice row, which travels in every snapshot: this is the ring the panels draw, and the panel
        // that shows it is the client's business.
        if (done == 0) notice(NOTICE_WARN, "§eNo pattern of this interface could be shifted (" + skipped + " slot(s) refused)");
        else notice(NOTICE_INFO, "§aShifted " + done + " pattern(s) by " + bits
                + " bit(s), each capped by its own headroom; " + skipped + " slot(s) skipped");
    }

    /** Signed bit count of the action text ("+3", "-1", "2"); 0 when it is not a number or asks for nothing. */
    private static int signedBits(String text) {
        int bits;
        try {
            bits = Integer.parseInt(text == null ? "" : text.trim());
        } catch (NumberFormatException notANumber) {
            return 0;
        }
        return Math.max(-BITS_MAX, Math.min(BITS_MAX, bits));
    }

    /**
     * W46: Shift + locate. Puts the player on the ground next to the interface the browser shows, inside the same
     * dimension only.
     *
     * <p>A wireless terminal reaches interfaces of other dimensions ({@link InterfaceRef}, field dim). Moving a player
     * between worlds is a different job than picking a block to stand on (another world, another chunk, another
     * connection to the grid), so a request naming a target of another dimension is answered with a notice and nothing
     * else; the client's own highlight already shows where that interface is.</p>
     *
     * <p>The dimension is a field of the target, so this refusal is answered without touching the target's world - it
     * holds even for an interface whose chunk is no longer loaded. Only after it does {@link InterfaceRef#usable}
     * re-check that the host is still attached, still on this grid and still BUILD-writable. The index addresses the
     * list of the last snapshot exactly like {@link #renameInterface} and {@link #multiplyPatterns}: an out of range
     * index answers nothing instead of addressing its neighbour.</p>
     *
     * <p>The move itself is PeTargetNav.teleport (utils), which is the one definition of "put the player next to a
     * coordinate": the standing-place search and the way the player is moved left this class so that the watch panel can
     * use the same two answers instead of copying them. Its same-dimension branch is EntityPlayerMP.setPositionAndUpdate
     * (EntityPlayerMP:1020-1023) followed by a facing update, which is NetHandlerPlayServer.setPlayerLocation
     * (NetHandlerPlayServer:443-451): that one resets the moved flag of the connection, writes its last known position,
     * moves the entity and sends S08PacketPlayerPosLook, so the client is corrected by the protocol and nothing has to
     * be synced here. The facing is what makes the shift-locate land as "in front of that interface" instead of "in a
     * random direction beside it", and it is the same helper the client's own highlight uses, so both halves agree.</p>
     *
     * <p>The spot is searched here as well as inside the helper, on purpose: the notice names the landing coordinates
     * (pe.ae.teleport_done takes x y z), and a helper that answered "moved" would leave them unknown. The search is the
     * same 7x7x5 box of blockExists/isAirBlock/isSideSolid questions, one tick later than the identical answer the
     * helper gets, so the notice cannot name a different place than the one the player landed on.</p>
     *
     * <p>It touches no screen: the window of this container is closed by the client itself, which is why "no safe spot"
     * and the two refusals leave their notice for the next time the terminal is open (the ring outlives the container,
     * :812-819).</p>
     */
    private void teleportInterface(int index) {
        if (!permission(SecurityPermissions.BUILD)) return;
        InterfaceRef ref = interfaceAt(index);
        if (ref == null) return;
        if (ref.dim != player.dimension) {
            notice(NOTICE_WARN, "pe.ae.teleport_other_dim", ref.dim);
            return;
        }
        IGridNode node = node();
        if (!ref.usable(node == null ? null : node.getGrid(), player)) return;
        if (!(player instanceof EntityPlayerMP)) return;
        int[] spot = PeTargetNav.safeSpot(player.worldObj, ref.x, ref.y, ref.z);
        if (spot == null || !PeTargetNav.teleport((EntityPlayerMP) player, ref.dim, ref.x, ref.y, ref.z)) {
            notice(NOTICE_WARN, "pe.ae.teleport_no_spot");
            return;
        }
        notice(NOTICE_INFO, "pe.ae.teleport_done", spot[0], spot[1], spot[2]);
    }

    /** Value of a preference action, or the current one when the text is not a number inside [min, max]. */
    private static int choice(String text, int min, int max, int fallback) {
        int value;
        try {
            value = Integer.parseInt(text == null ? "" : text.trim());
        } catch (NumberFormatException notANumber) {
            return fallback;
        }
        return value < min || value > max ? fallback : value;
    }

    /**
     * Interfaces of the grid in a stable order: block form and part form, sorted by position then side. AE2 keeps its
     * machinery in a HashMap keyed by machine class (appeng/me/Grid.java:45, published unordered at :88-89) and each
     * machine set is an unordered Set (:215), so iteration order is never used as identity here.
     */
    private List<InterfaceRef> collectInterfaces(IGridNode node) {
        List<InterfaceRef> refs = new ArrayList<>();
        if (node == null || node.getGrid() == null) return refs;
        IGrid grid = node.getGrid();
        for (Class<? extends appeng.api.networking.IGridHost> cls : grid.getMachinesClasses()) {
            boolean block = TileInterface.class.isAssignableFrom(cls);
            boolean part = PartInterface.class.isAssignableFrom(cls);
            boolean allowedGt = ChamberPatternHost.class.isAssignableFrom(cls) && ChamberPatternSlots.supports(cls.getName());
            if (!block && !part && !allowedGt) continue;
            for (IGridNode machine : grid.getMachines(cls)) {
                appeng.api.networking.IGridHost host = machine.getMachine();
                InterfaceRef ref = null;
                if (block && host instanceof TileInterface) ref = InterfaceRef.block((TileInterface) host);
                else if (part && host instanceof PartInterface) ref = InterfaceRef.part((PartInterface) host);
                else if (allowedGt && host != null && cls == host.getClass())
                    ref = InterfaceRef.viewable((ChamberPatternHost) host, grid);
                if (ref == null) continue;
                boolean duplicate = false;
                for (InterfaceRef seen : refs) duplicate |= seen.sameKey(ref);
                if (!duplicate) refs.add(ref);
            }
        }
        Collections.sort(refs, InterfaceRef.ORDER);
        return refs;
    }

    /**
     * P2-B2: the interface list the whole terminal works with - one enumeration, one filter. The browser pages through
     * it, a click addresses its ordinals, and a delivery resolves against it, so {@link #SW_DISPLAY} cannot move the
     * list under one of those readers and leave the other on the unfiltered one.
     *
     * <p>The two filters are the two answers the switch offers besides "everything": {@link #DISPLAY_VISIBLE} keeps the
     * interfaces this player may build on - the ones whose pattern slots the terminal is allowed to show and write - and
     * {@link #DISPLAY_NOT_FULL} keeps the ones with a free pattern slot. They differ from each other and from
     * {@link #DISPLAY_ALL} on a real network, which is the whole point: no state of a three way switch is a no-op.</p>
     */
    private List<InterfaceRef> interfaceList(IGridNode node) {
        return visibleInterfaces(collectInterfaces(node), node);
    }

    private List<InterfaceRef> visibleInterfaces(List<InterfaceRef> all, IGridNode node) {
        int mode = setting(SW_DISPLAY);
        if (mode == DISPLAY_ALL || all.isEmpty()) return all;
        IGrid grid = node == null ? null : node.getGrid();
        List<InterfaceRef> kept = new ArrayList<>();
        for (InterfaceRef ref : all) {
            if (mode == DISPLAY_VISIBLE) {
                // "Visible" is the BUILD answer: an interface without it is one whose pattern slots this terminal can
                // neither read nor write, so listing it would only offer rows that refuse every action.
                if (ref.mayBuild(grid, player)) kept.add(ref);
                continue;
            }
            IInventory patterns = ref.patterns();
            if (patterns != null && PatternUploader.freeSlot(patterns) >= 0) kept.add(ref);
        }
        return kept;
    }

    /**
     * P2-B2: one row of the mapping board. The stored identity is resolved against the whole interface list, not the
     * filtered one: an interface hidden by the display switch still exists, and calling it "gone" would be a lie the
     * player would act on by deleting a mapping that is still correct.
     */
    private static final class MapRow {

        final String key, label;
        final boolean gone;

        MapRow(String key, String label, boolean gone) {
            this.key = key; this.label = label; this.gone = gone;
        }
    }

    /**
     * Change detector of the board: the map itself and every key and label the resolution reads. It is asked of the
     * whole interface list, not of the filtered one the browser pages through - an interface hidden by the display
     * switch still decides whether a stored identity resolves or is gone.
     */
    private int boardSignature(List<InterfaceRef> all) {
        int value = mapVersion;
        for (InterfaceRef ref : all) value = value * 31 + ref.key().hashCode() * 17 + ref.name().hashCode();
        return value;
    }

    /**
     * P2-B2: the resolved board, rebuilt only when {@link #boardSignature()} moves. Entries are sorted by key so the
     * board reads the same on every snapshot, and only the first {@link #MAP_BOARD_MAX} are kept: the list is a display
     * of the map, not the map, and a terminal whose map is longer still resolves every entry when a pattern is
     * delivered.
     */
    private void rebuildMapBoard(NBTTagCompound map, List<InterfaceRef> all) {
        mapBoard.clear();
        List<String> keys = new ArrayList<>();
        for (Object key : map.func_150296_c()) if (key instanceof String) keys.add((String) key);
        Collections.sort(keys);
        for (String key : keys) {
            if (mapBoard.size() >= MAP_BOARD_MAX) break;
            String identity = map.getString(key).trim();
            if (identity.isEmpty()) continue;
            InterfaceRef found = null;
            for (InterfaceRef ref : all) if (identity.equals(ref.key())) { found = ref; break; }
            mapBoard.add(new MapRow(key, found == null ? identity : found.name(), found == null));
        }
    }

    /**
     * P2-B2: the mapping board block of the snapshot. {@code all} is null when the terminal has no BUILD permission, in
     * which case the rows cannot be resolved into anything to read - the count still travels, so the board can say the
     * map is not empty instead of claiming it is.
     */
    private void mapBoardTag(NBTTagCompound tag, List<InterfaceRef> all) {
        NBTTagCompound map = host.uploadMap(false);
        tag.setInteger("mapCount", map == null ? 0 : map.func_150296_c().size());
        NBTTagList rows = new NBTTagList();
        tag.setTag("mapBoard", rows);
        if (all == null || map == null) { mapBoard.clear(); boardSignature = 0; return; }
        int signature = boardSignature(all);
        if (signature != boardSignature) { boardSignature = signature; rebuildMapBoard(map, all); }
        for (MapRow row : mapBoard) {
            NBTTagCompound value = new NBTTagCompound();
            value.setString("k", row.key);
            value.setString("n", row.label);
            value.setByte("s", (byte) (row.gone ? 1 : 0));
            rows.appendTag(value);
        }
    }

    /** One interface reachable from this terminal: block form (TileInterface) or part form (PartInterface). */
    public static final class InterfaceRef {
        static final Comparator<InterfaceRef> ORDER = (a, b) -> {
            if (a.x != b.x) return Integer.compare(a.x, b.x);
            if (a.y != b.y) return Integer.compare(a.y, b.y);
            if (a.z != b.z) return Integer.compare(a.z, b.z);
            if (a.side != b.side) return Integer.compare(a.side, b.side);
            // Block form carries no part instance, so "part != null" is the block-before-part tie break.
            return Integer.compare(a.part != null ? 1 : 0, b.part != null ? 1 : 0);
        };

        private final TileInterface tile;
        private final PartInterface part;
        private final TileEntity host;
        private final ChamberPatternHost viewable;
        private final long patternRevision;
        private final int x, y, z, side;
        /** Dimension of the host. A wireless terminal reaches interfaces of other dimensions, so x/y/z alone is not a
         * location; both factories below reject a host without a world, so this is always a real dimension id. */
        private final int dim;
        /** Label as it was when the list was built; a rename shows from the next {@link TerminalContainer#refresh()}. */
        private final String name;

        private InterfaceRef(TileInterface tile, PartInterface part, ChamberPatternHost viewable, TileEntity host, int side, String name) {
            this.tile = tile; this.part = part; this.viewable = viewable; this.host = host; this.side = side; this.name = name;
            patternRevision = viewable == null ? 0 : viewable.pe$terminalPatternRevision();
            this.x = host.xCoord; this.y = host.yCoord; this.z = host.zCoord;
            this.dim = host.getWorldObj().provider.dimensionId;
        }

        static InterfaceRef block(TileInterface tile) {
            if (tile == null || tile.getWorldObj() == null) return null;
            return new InterfaceRef(tile, null, null, tile, ForgeDirection.UNKNOWN.ordinal(), displayName(tile, null));
        }

        static InterfaceRef part(PartInterface part) {
            TileEntity host = part == null || part.getHost() == null ? null : part.getHost().getTile();
            if (host == null || host.getWorldObj() == null) return null;
            return new InterfaceRef(null, part, null, host, part.getSide().ordinal(), displayName(null, part));
        }

        static InterfaceRef viewable(ChamberPatternHost viewable, IGrid grid) {
            if (viewable == null || !viewable.shouldDisplay()) return null;
            TileEntity host = viewable.getTileEntity();
            IInventory patterns = viewable.getPatterns();
            if (host == null || host.getWorldObj() == null || patterns == null || viewable.rows() <= 0
                    || viewable.rowSize() != INTERFACE_COLUMNS || patterns.getSizeInventory() <= 0) return null;
            InterfaceRef ref = new InterfaceRef(null, null, viewable, host, ForgeDirection.UNKNOWN.ordinal(), viewable.getName());
            return ref.attached() && ref.onGrid(grid) ? ref : null;
        }

        /**
         * Row label of the browser. A named host answers with DualityInterface.getTermName (:1456-1467), which on that
         * path is the custom name and nothing else - and for the block form it is the only public route to it. An
         * unnamed host keeps the item name it always had, because the helper's fallback is the unlocalised name
         * ("item.appliedenergistics2.ItemPartInterface") or the word "Nothing", which is worse than the item name.
         */
        private static String displayName(TileInterface tile, PartInterface part) {
            if (part != null) {
                if (part.hasCustomName()) return part.getInterfaceDuality().getTermName();
                ItemStack stack = part.getItemStack();
                return stack == null ? "" : stack.getDisplayName();
            }
            if (tile.hasCustomName()) return tile.getInterfaceDuality().getTermName();
            ItemStack stack = new ItemStack(tile.getBlockType(), 1, tile.getBlockMetadata());
            return stack.getItem() == null ? "" : stack.getDisplayName();
        }

        IInventory patterns() {
            if (viewable != null) return viewable.shouldDisplay() && viewable.rows() > 0 ? viewable.getPatterns() : null;
            if (part != null) return part.getInterfaceDuality().getPatterns();
            return tile.getInterfaceDuality().getPatterns();
        }

        /** W48: identity across snapshots - dimension, position and side are what tells two interfaces apart. */
        String key() {
            return dim + "/" + x + "/" + y + "/" + z + "/" + side;
        }

        /** A2: the label a delivery line names the target by - the one the browser row shows. */
        String name() { return name; }
        boolean dynamicRows() { return viewable != null; }

        boolean replace(int slot, ItemStack expected, ItemStack replacement) {
            return viewable.pe$replaceTerminalPattern(patternRevision, slot, expected, replacement);
        }

        /**
         * A2: true when {@code wanted} names this interface - its label (ignoring case, which a typed key should),
         * its position as {@code x,y,z}, or its full identity under {@link #key()}. Three forms and no fuzzy match, so
         * "which interfaces answer to this key" is a decidable question and the resolver can count the answers.
         */
        boolean named(String wanted) {
            return wanted.equalsIgnoreCase(name) || wanted.equals(x + "," + y + "," + z) || wanted.equals(key());
        }

        /** A2: the host still is where it was - attached, loaded, and the tile that holds it. */
        boolean attached() {
            return host != null && !host.isInvalid() && host.getWorldObj() != null
                    && host.getWorldObj().blockExists(x, y, z)
                    && host.getWorldObj().getTileEntity(x, y, z) == host
                    && (part == null || (host instanceof IPartHost && ((IPartHost) host).getPart(part.getSide()) == part))
                    && (viewable == null || (viewable.shouldDisplay() && viewable.getTileEntity() == host
                            && viewable.rows() > 0 && viewable.rowSize() == INTERFACE_COLUMNS));
        }

        /** A2: this interface is still a live machine of {@code grid}. */
        boolean onGrid(IGrid grid) {
            if (grid == null) return false;
            IGridNode node = node();
            return node != null && node.isActive() && node.getGrid() == grid
                    && (viewable == null || node.getMachine() == viewable);
        }

        /** A2: BUILD still allowed - no security grid at all counts as allowed, exactly as {@link #usable} counts it. */
        boolean mayBuild(IGrid grid, EntityPlayer player) {
            if (grid == null) return false;
            ISecurityGrid security = grid.getCache(ISecurityGrid.class);
            return security == null ? !dynamicRows() : security.hasPermission(player, SecurityPermissions.BUILD);
        }

        /**
         * A2: the write back of a pattern delivered into {@link #patterns()}. The part form also saves the part itself,
         * the way {@link #rename} does: a part keeps its own NBT and its host only forwards the dirty flag.
         */
        void dirty() {
            if (part != null) part.saveChanges();
            host.markDirty();
        }

        /** W48: world of the host, or null when it was unloaded; a crafting pattern decode needs one
         * (PatternHelper:105 runs the recipe lookup against it, DualityInterface:514 passes the host's). */
        World hostWorld() {
            return host == null ? null : host.getWorldObj();
        }

        /**
         * Writes a new label on the host, and only there: this container stores no copy of it. The block form goes
         * through AEBaseTile.setCustomName (:451-454), which keeps it in the tile and saves with the chunk; the part
         * form through AEBasePart.setCustomName (AEBasePart:172-175), which writes the display name of the part item
         * stack and therefore needs the host marked for save as well (AEBasePart:163-165). Both forms implement
         * {@link ICustomNameObject} - AEBaseTile:53 and AEBasePart:73 - so AE2FC's dual interface, which extends one of
         * them, takes the same path, and a future third host is checked instead of assumed. The TE is marked dirty for
         * both, which costs nothing and covers a host that persists a name outside its tile data.
         */
        boolean rename(String name) {
            Object target = part != null ? part : tile;
            if (!(target instanceof ICustomNameObject)) return false;
            ((ICustomNameObject) target).setCustomName(name);
            if (part != null) part.saveChanges();
            host.markDirty();
            return true;
        }

        private IGridNode node() {
            if (viewable != null) return viewable.getGridNode(ForgeDirection.UNKNOWN);
            if (part != null) return part.getActionableNode();
            return tile.getActionableNode();
        }

        /**
         * P2-B1: opens this interface's own GUI for {@code player}, on the two paths a right click on the host already
         * takes - {@code AEBlock:292} uses {@link AEGuiHandler#BLOCK} for a block, {@code PEPartPagedInterface:41} uses
         * {@code PART_INTERFACE_BASE + side} for a part. Nothing else than the host and the GUI id is needed, because
         * this handler rebuilds the container of the target from the target itself (AEGuiHandler:87-95, :100-120).
         *
         * <p>The part path is answered only for our own paged part: the id would open nothing for a plain AE2
         * PartInterface, because that handler branch requires {@link PEPartPagedInterface} (AEGuiHandler:115), and a
         * window that opens onto no container is worse than a line that says so. Answers false when the GUI could not be
         * asked for at all.</p>
         */
        boolean openGui(EntityPlayer player) {
            if (viewable != null || player == null || host == null || host.getWorldObj() == null) return false;
            int id = part == null ? AEGuiHandler.BLOCK
                    : part instanceof PEPartPagedInterface ? AEGuiHandler.PART_INTERFACE_BASE + side : -1;
            if (id < 0) return false;
            player.openGui(PECore.instance, id, host.getWorldObj(), x, y, z);
            return true;
        }

        boolean sameKey(InterfaceRef other) {
            return other != null && x == other.x && y == other.y && z == other.z && side == other.side
                    && part == other.part && tile == other.tile && viewable == other.viewable;
        }

        /**
         * Live re-check before a pattern swap: still attached, still on this grid, BUILD still allowed. A2 split the
         * three answers out of it ({@link #attached}, {@link #onGrid}, {@link #mayBuild}) so a delivery can say which
         * one failed; the conjunction here is the same three checks in the same order, so nothing else changed.
         */
        boolean usable(IGrid grid, EntityPlayer player) {
            return attached() && onGrid(grid) && mayBuild(grid, player);
        }
    }
}