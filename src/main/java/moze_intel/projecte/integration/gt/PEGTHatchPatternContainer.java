package moze_intel.projecte.integration.gt;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import appeng.api.implementations.ICraftingPatternItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ICrafting;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.util.GTUtility;
import moze_intel.projecte.utils.PELogger;

/**
 * The vanilla container of the hatch pages: the player inventory plus <b>one of the pages</b> of the port the window
 * belongs to, addressed through that port's own API only.
 *
 * <p><b>One container, many families.</b> The window id decides which pages a window can reach
 * ({@link PEGTHatchGuiHandler#familyOf(int)}), and the family is fixed for the life of the window:</p>
 * <ul>
 * <li>{@link #FAMILY_PATTERN} - role 1's three pages ({@link #KIND_PATTERNS}, {@link #KIND_SHARED},
 * {@link #KIND_PER_PATTERN}), exactly as before.</li>
 * <li>{@link #FAMILY_MANUAL} - role 2's manual input slots ({@link #KIND_MANUAL}), all of them on one page: 121 (11x11)
 * on dark matter, or 18 items over 18 tanks on the two upper tiers.</li>
 * <li>{@link #FAMILY_STOCKING} - role 3's item buffer ({@link #KIND_STOCKING}), {@value #STOCKING_PAGE} slots per page
 * (the 64 slot block is 4 pages and the 256 slot block 16; the dark matter hatch has carried no role 3 row since wave 25).</li>
 * <li>{@link #FAMILY_MAINTENANCE} - role 8 ({@link #KIND_MAINTENANCE}): no content slots at all; the page shows the
 * tier's time multiplier and, on the celestial block, its duration lock, edited through
 * {@link PEGTHatchNetwork#PE_PARAM_PERCENT}, {@link PEGTHatchNetwork#PE_PARAM_LOCK_TICKS} and
 * {@link PEGTHatchNetwork#PE_PARAM_LOCK_ONOFF}.</li>
 * <li>{@link #FAMILY_BLOOD_INPUT} - the BloodMagic 64 slot item group ({@link #KIND_BLOOD_INPUT}) on one page: role 40's
 * altar input ({@code MTEHatchBloodInputPort}, the red matter block) or {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}'s
 * star crushing offering bus ({@code MTEHatchStarInputPort}, the pan-galactic block). Nothing is encoded there either way,
 * the two rows hold the same page shape and differ only in which port the block hands the window.</li>
 * <li>{@link #FAMILY_BLOOD_PATTERN} - role 41's BloodMagic pattern group ({@link #KIND_BLOOD_PATTERN}), the celestial
 * block's 256 encoded patterns ({@code MTEHatchBloodPatternPort}) paged {@value #PATTERN_PAGE} at a time. Only the
 * pattern region is reachable from this page: the port's own not-consumed regions belong to the altar readers, not to
 * the window.</li>
 * <li>{@link #FAMILY_DAISY_FIELD} - role 50's material group ({@link #KIND_DAISY_FIELD}) on one page: the 64 slots (8x8)
 * of {@code MTEHatchDaisyFieldPort}, no pattern region and no shared region. A family of its own rather than a third port
 * inside {@link #FAMILY_BLOOD_INPUT}: that family resolves its port by <i>support</i>, and every block carrying this row
 * carries one of its two rows as well, so a third port there would have no unambiguous owner - see
 * {@link #pe$daisySlots()}.</li>
 * <li>{@link #FAMILY_VIOLENT_MOON} - role 51's ({@link #KIND_VIOLENT_MOON}) <b>one page per machine</b>
 * ({@code MTEHatchViolentMoonPort}, 28 / 56 / 112 slots in the port). Page {@code p} shows machine {@code p} in its first
 * content slot and that machine's <i>own</i> 3x9 encoded pattern area in the {@value #VIOLENT_MOON_PATTERNS} slots after
 * it, so the page count is the machine count (1 / 2 / 4) and no page mixes two machines' patterns - the flat
 * {@value #PATTERN_PAGE} slot window that did is what this page shape replaced. A family of its own for the reason the
 * daisy field has one, only sharper: the page shape belongs to no other family, and the pan-galactic block carries role 41
 * as well, so the BloodMagic pattern family - which picks its port by support - could not own a second one.</li>
 * <li>{@link #FAMILY_ENDOFLAME_PORTS} - role 45's <b>two</b> material ports ({@link #KIND_ENDOFLAME_FUEL} and
 * {@link #KIND_ENDOFLAME_CELL}) as one 64 slot page each: page 0 is the fuel port and page 1 the dandelifeon cell port -
 * except that a block which has not materialised its fuel port yet shows the cells on page 0, so no page is the empty
 * one. One family and one id, unlike the daisy field above, because both ports belong to <i>one</i> role and the open
 * request a client may send carries a role and not a port - a second id for the same role would be unreachable. The page
 * therefore selects the port ({@code stepPage}), which is the same mechanism the two pattern lists use to select a range
 * of their port; nothing here invents a second one.</li>
 * <li>{@link #FAMILY_MANA_VACUUM} and {@link #FAMILY_CELESTIAL_OVERFLOW} - roles 44 and 46, which carry no port and no
 * slot at all: a window of either family is valid but <b>empty</b> (every branch below answers 0 / null / no-op without
 * touching a port), and the families exist so every id {@code PEGTHatchGuiHandler} answers has exactly one family and one
 * role, like every other id of the line. Their player-facing interface is the role panel's pane.</li>
 * </ul>
 * <p><b>The list above stops at family 10 and is kept as the record of the rows it describes.</b> Every later row added a
 * family of its own on the same terms - 11 the two alchemy chambers, 12 the Gaia nightmare, 13/14 the two Thaumcraft
 * cores, 15 the infusion matrix, 16 the node anchor, 17 the heavenly research table, 18 the two bee nests, 19 the
 * bacterial vat, and wave 25's 20/21/22 - role 64's 121 slot send cache, role 65's and role 66's twenty-five fluid
 * tanks. Their constants ({@code FAMILY_ALCHEMY_CHAMBERS} onwards) sit in the same block as the ten above, each with the
 * paragraph that says why it could not join one of them.</p>
 * The slot table is built once, in the constructor, for the family the window was opened with; a page turn only moves the
 * window over that table, never the table itself.
 *
 * <p><b>角色 15 的维度标记格不在这张表里。</b>它属于方块自己的<b>集气仓页面</b>
 * （{@code PEGTHatchGasChamberContainer} / {@code PEGTHatchGasChamberGui}，窗口 id
 * {@code Constants.PEGT_GAS_CHAMBER_GUI}），是那一页唯一的内容格；本窗口一个字节都不为它让路，所以它的高度、按钮栏与
 * 箭头命中区与加入这一格之前逐像素相同。</p>
 *
 * <p><b>Pages</b> ({@link #kind()}):</p>
 * <ul>
 * <li>{@link #KIND_PATTERNS} - the encoded patterns of the current page, 36 of them (9x4), gated to
 * {@link appeng.api.implementations.ICraftingPatternItem} through {@link MTEHatchPatternInputPort#pe$acceptsPattern}
 * (port:334); the page index walks the whole array, so 240 patterns are 7 pages and 720 are 20.</li>
 * <li>{@link #KIND_SHARED} - the shared not-consumed catalogue, all 81 slots at
 * {@link MTEHatchPatternInputPort#pe$sharedStart()} (port:252).</li>
 * <li>{@link #KIND_PER_PATTERN} - the nine not-consumed slots of one pattern at
 * {@link MTEHatchPatternInputPort#pe$perPatternStart(int)} (port:256).</li>
 * </ul>
 *
 * <p><b>Why the slot list never changes.</b> A click packet names a slot by its position in {@code inventorySlots}, so a
 * list that is rebuilt between the client's click and the server's handling addresses the wrong slot - the classic
 * duplication bug. This container therefore builds one fixed list of {@link #contentSlots()} content slots plus the 36
 * player slots - once, in the constructor, for the family the window opened with - and gives every content slot a
 * <i>computed</i> absolute index ({@code ContentSlot#getSlotIndex()}), and the whole page state is three ints. That is the same design AE2's paged container in this mod uses
 * ({@code integration/ae2/PagedContainer:49-67}, page sync at :90-102), and the page only ever moves on the server:
 * the client sends a request ({@link PEGTHatchNetwork#requestPage}) and adopts the answer the server broadcasts
 * through the vanilla container progress bar channel.</p>
 *
 * <p><b>Server authority.</b> {@link #pe$applyRequest} is the only writer of {@link #kind()}, {@link #page()},
 * {@link #patternIndex()} and of role 8's three parameters; it is called from a message handler that resolves the container from
 * {@code player.openContainer}, never from the packet's own numbers. The client container's copies of those fields
 * change only in {@link #updateProgressBar}, i.e. only from what the server sent.</p>
 */
public final class PEGTHatchPatternContainer extends Container {

    /** Page of the pattern array: 36 pattern slots of the current page. */
    public static final int KIND_PATTERNS = 0;
    /** Page of the shared not-consumed catalogue, 9x9. */
    public static final int KIND_SHARED = 1;
    /** Page of one pattern's own nine not-consumed slots, 3x3. */
    public static final int KIND_PER_PATTERN = 2;
    /** Role 2's manual input slots, all of them on one page. */
    public static final int KIND_MANUAL = 3;
    /** Role 3's item declarations, {@value #STOCKING_PAGE} of them per page. */
    public static final int KIND_STOCKING = 4;
    /** Role 8: no content slots, only the role's two parameters. */
    public static final int KIND_MAINTENANCE = 5;
    /** Role 40: a plain item region, {@code MTEHatchBloodInputPort#pe$slotCount()} slots on one page. */
    public static final int KIND_BLOOD_INPUT = 6;
    /** Role 41: the encoded patterns of {@code MTEHatchBloodPatternPort}, {@value #PATTERN_PAGE} per page. */
    public static final int KIND_BLOOD_PATTERN = 7;
    /** Role 50: a plain item region, {@code MTEHatchDaisyFieldPort#pe$slotCount()} slots (64, an 8x8 square) on one page. */
    public static final int KIND_DAISY_FIELD = 8;
    /**
     * Role 51: <b>one machine per page</b> - content slot 0 is machine {@code page} and content slots 1..27 are that
     * machine's own 3x9 pattern area - so a slot's position on the page decides whether it takes a machine or an encoded
     * pattern, and {@link #absoluteOf(int, int)} turns that position into the port slot behind it.
     */
    public static final int KIND_VIOLENT_MOON = 9;
    /** Role 44: no content slots at all - the chamber has no material port, only its status line on the panel. */
    public static final int KIND_MANA_VACUUM = 10;
    /** Role 45's fuel port: a plain item region, {@code MTEHatchBotaniaManaPort#PE_SLOTS} slots (64, an 8x8 square). */
    public static final int KIND_ENDOFLAME_FUEL = 11;
    /** Role 45's dandelifeon cell port: the same 64 slot shape, the other of the row's two ports. */
    public static final int KIND_ENDOFLAME_CELL = 12;
    /** Role 46: no content slots - the overflow array carries neither slots nor counts. */
    public static final int KIND_CELESTIAL_OVERFLOW = 13;
    /**
     * Roles 47/48: one 3x9 <b>ghost pattern area</b> a page ({@link #ALCHEMY_PAGE} slots), read from the block's one
     * alchemy port - the red matter chamber has one area, the celestial chamber two.
     */
    public static final int KIND_ALCHEMY_PATTERNS = 14;
    /** Role 49: ten <b>real</b> item slots - slot 0 the katar, 1-9 the two gaia ingots ({@code MTEHatchGaiaNightmarePort}). */
    public static final int KIND_GAIA_NIGHTMARE = 15;
    /**
     * {@link HatchRole#AURA_CORE_ARCANE}: <b>one area a page</b> - its two header slots (the arcane workbench and the wand,
     * or the jarred node on a node tier) and that area's own 3x9 pattern grid, {@value #ARCANE_PAGE} slots in all. Like role
     * 51 the page is one whole region of the port, so {@link #absoluteOf(int, int)} is what turns a position on the page
     * into the port slot behind it.
     */
    public static final int KIND_ARCANE_PAGE = 16;
    /** {@link HatchRole#AURA_CORE_CRUCIBLE}: the same idea with <b>one</b> header slot - {@value #CRUCIBLE_PAGE} slots a page. */
    public static final int KIND_CRUCIBLE_PAGE = 17;
    /**
     * {@link HatchRole#INFUSION_MATRIX_CELESTIAL}: <b>its structure region plus one page of patterns</b> - the eleven
     * structure slots (the matrix, the two absorbing wells and the 4 + 4 stones and bricks) and that page's own 27 pattern
     * slots, {@value #INFUSION_PAGE} in all. Unlike the two aura cores the structure is the <b>same</b> eleven port slots
     * on every page, so the absolute slot behind a structure position is the position itself; only the pattern area moves.
     */
    public static final int KIND_INFUSION_PAGE = 18;
    /**
     * 角色 55 {@code HatchRole#NODE_ANCHOR_CELESTIAL}: <b>一页一格</b>——那一格吃任何物品换源质
     * （{@code MTEHatchNodeAnchorPort#PE_INPUT_SLOT}）。页上没有第二个格子：工厂里的类型列表与五个开关是这一页的
     * 控制块，不是内容槽。
     */
    public static final int KIND_NODE_ANCHOR = 19;
    /**
     * 角色 56 {@code HatchRole#RESEARCH_TABLE_CELESTIAL}: <b>一页九格</b>——3x3 的研究笔记队列
     * （{@code MTEHatchHeavenlyResearchPort#PE_INPUT_SLOTS}，0..8 号槽，绝对槽号恒等）。那 27 格幽灵样板是 AE2 的
     * 编码区，不属于这一页；六行源质块是控制块，也不计在这里。
     */
    public static final int KIND_HEAVENLY_RESEARCH = 20;

    /**
     * 角色 57/58：两个蜂巢仓的十格 / 九格真物品。一页一种格子，页数恒为 1，页签只换格区下面的控件带
     * （{@link #BEE_BAND_HEIGHT}），不动这里。
     */
    public static final int KIND_BEE_PAGE = 21;
    /**
     * 角色 61/62：一页五个格，<b>两种语义共用一个 kind</b>——0 号是放射材料（真持有），1..4 是幽灵培养皿（只记副本）。
     * 语义差别在端口里（{@link PeBioVatPort}），不靠 kind 区分：页只按 {@code local} 排格子，端口决定哪一格能放能取。
     */
    public static final int KIND_BIOVAT_PAGE = 22;
    /**
     * 角色 64 的 121 格物品缓存：一页装完（11x11），页只是这块区域上的一个窗口——与角色 2 的 121 格同一个形状，
     * 所以它和角色 2 一起走"背包挪到格区下方"的那条布局（见 {@link #pe$invBelow()}）。
     */
    public static final int KIND_WIRELESS_SEND_BUS = 23;
    /**
     * 角色 65 的 25 个流体罐（5x5）：格子只是位置与点击区，内容是流体。本工程没有流体的 {@code Slot}（GUI 是原版
     * {@code GuiContainer}，{@link ContentSlot} 只能拿 {@code ItemStack}），所以这一族的格子建在空库存上、由
     * {@link #pe$fluidCell(int)} 答内容，点击在 {@link #slotClick} 里自己的那一臂上结算。
     */
    public static final int KIND_MANUAL_FLUID = 24;
    /** 角色 66 的 25 个流体罐（5x5），与角色 65 同一张格子和同一套交互。 */
    public static final int KIND_WIRELESS_SEND_HATCH = 25;

    /** Window family of role 1: the three pattern pages (see the class doc). */
    public static final int FAMILY_PATTERN = 0;
    /** Window family of role 2: the manual input slots. */
    public static final int FAMILY_MANUAL = 1;
    /** Window family of role 3: the stocking item buffer. */
    public static final int FAMILY_STOCKING = 2;
    /** Window family of role 8: the maintenance page. */
    public static final int FAMILY_MAINTENANCE = 3;
    /** Window family of role 40: the red matter block's BloodMagic item group. */
    public static final int FAMILY_BLOOD_INPUT = 4;
    /** Window family of role 41: the celestial block's BloodMagic pattern group. */
    public static final int FAMILY_BLOOD_PATTERN = 5;
    /** Window family of role 50: the white daisy field's material group. */
    public static final int FAMILY_DAISY_FIELD = 6;
    /** Window family of role 51: the violent moon port's machine slots and their pattern areas. */
    public static final int FAMILY_VIOLENT_MOON = 7;
    /** Window family of role 44: no port and no slots, so no page of it is ever built. */
    public static final int FAMILY_MANA_VACUUM = 8;
    /**
     * Window family of role 45: <b>two</b> 64 slot ports, one per page - the fuel port on page 0 and the dandelifeon cell
     * port on page 1, with the cells on page 0 while the fuel port has not been materialised. One family, because the open
     * request carries a role and not a port, and the page axis is the mechanism this container already uses to show one
     * port a page at a time.
     */
    public static final int FAMILY_ENDOFLAME_PORTS = 9;
    /** Window family of role 46: no port and no slots, so no page of it is ever built. */
    public static final int FAMILY_CELESTIAL_OVERFLOW = 10;
    /**
     * Window family of roles 47 and 48: the alchemy chambers' ghost pattern areas. <b>One</b> family for two roles,
     * because both rows read the block's single alchemy port and it is the block that decides how many areas that port
     * carries ({@code MTEHatchProjectEBase#pe$alchemyAreas()}) - unlike the BloodMagic pair there is no second candidate
     * to choose between, and no block carries both rows ({@code MTEHatchRedMatterUltimate} carries 47,
     * {@code MTEHatchPanGalactic} 48).
     */
    public static final int FAMILY_ALCHEMY_CHAMBERS = 11;
    /**
     * Window family of role 49: the nightmare's katar slot and its nine input slots. Its own family, for the reason the
     * daisy field has one: the pan-galactic block carries role 50 <i>as well</i> ({@code MTEHatchPanGalactic}), and
     * {@link #FAMILY_DAISY_FIELD} resolves its port by support, so a second port inside it would have no unambiguous owner.
     */
    public static final int FAMILY_GAIA_NIGHTMARE = 12;
    /**
     * Window family of {@link HatchRole#AURA_CORE_ARCANE}: the arcane core's areas, two header slots and one 3x9 pattern
     * grid each. Its own family on the rule {@link #FAMILY_GAIA_NIGHTMARE} follows - the page axis is the <b>area</b>, and
     * the port is this row's alone, so nothing here has to choose between two ports of one block.
     */
    public static final int FAMILY_ARCANE_CHAMBERS = 13;
    /** Window family of {@link HatchRole#AURA_CORE_CRUCIBLE}: the crucible core's areas, one crucible slot and one 3x9 grid each. */
    public static final int FAMILY_CRUCIBLE_CHAMBERS = 14;
    /**
     * Window family of {@link HatchRole#INFUSION_MATRIX_CELESTIAL}: one port, one page shape - the shared structure region
     * and 27 of the port's 135 patterns, five pages in all. Its own family on the rule the aura cores follow: the page axis
     * is the <b>pattern block</b> (27 at a time), and five pages of 38 would not fit {@code PATTERN_PAGE}'s 36 slot window.
     */
    public static final int FAMILY_INFUSION_CHAMBERS = 15;
    /**
     * 角色 55 的窗口族：一格销毁槽加一块控制（类型列表 + 应用 + 五个开关）。一族一行一个端口，
     * 与角色 49/52/53/54 同一条规则：端口是本行独有的，所以没有“两个端口选哪个”的问题。
     */
    public static final int FAMILY_NODE_ANCHOR = 16;
    /**
     * 角色 56 的窗口族：一格研究笔记槽，下面六行原初源质的代价与节点存量。它是块自己那个研究台端口
     * （{@code pe$heavenlyPortIfAny()}），一族一行。
     */
    public static final int FAMILY_HEAVENLY_RESEARCH = 17;

    /**
     * 角色 57/58 两个蜂巢仓（伊甸园 / 失乐园）合成一族：一页一种格子、一个端口、页数恒为 1，两行的差别只在槽数
     * （10 对 9）和「灭绝」与「安乐」这一对动作上——两者都由 {@link #pe$beeRole()} 从方块的支持位答出来。
     */
    public static final int FAMILY_BEE = 18;
    /**
     * 角色 61/62 的窗口族：细菌培养缸两行的五个格（1 个放射材料格 + 4 个幽灵培养皿格）。
     *
     * <p><b>为什么这两行必须有页。</b>它们的格子要能放物品，而放物品需要"玩家背包 + NEI 物品面板"——那两者只有
     * {@code GuiContainer} 页面才有；总览那块自绘屏幕没有背包、NEI 也不会铺上去。两行一个族、一个 id
     * （{@code Constants#PEGT_BIOVAT_GUI}），因为一个方块只带其中一行，页读的是端口自己的 {@link PeBioVatPort#role()}。</p>
     */
    public static final int FAMILY_BIOVAT = 19;

    /** 角色 64 的窗口族：无线发送总线那 121 格物品缓存（一页）。 */
    public static final int FAMILY_WIRELESS_SEND_BUS = 20;
    /** 角色 65 的窗口族：人工输入仓的 25 个流体罐（5x5，一页）。 */
    public static final int FAMILY_MANUAL_FLUID = 21;
    /** 角色 66 的窗口族：人工发送仓的 25 个流体罐（5x5，一页）。 */
    public static final int FAMILY_WIRELESS_SEND_HATCH = 22;
    /**
     * 流体格一行几个：25 个罐排成 5x5。写死成一行 5 个而不是按罐数开方，是因为两行的罐数都是 25——一个 5 列的方阵
     * 与角色 40/50 的 8x8、角色 2 的 11x11 用同一个 18px 足迹，窗口高度不必为流体页单开一条分支。
     */
    public static final int FLUID_CELL_COLUMNS = 5;
    /**
     * Slots one alchemy chamber page shows: <b>one whole 3x9 ghost pattern area</b> ({@value #ALCHEMY_PAGE}), so a page
     * break never cuts an area in half and the celestial tier's two areas are exactly page 0 and page 1. It is not
     * {@link #PATTERN_PAGE} because 36 is not a multiple of 27, and the page size is already a family property
     * ({@link #pe$pageSize()} answers one whole 64 slot port for role 45).
     */
    public static final int ALCHEMY_PAGE = MTEHatchAlchemyPatternPort.PE_PATTERN_SLOTS;
    /** Slots of <i>one</i> machine's ghost pattern area on role 51's page: 27, the port's own area size. */
    public static final int VIOLENT_MOON_PATTERNS = MTEHatchViolentMoonPort.PE_PATTERN_SLOTS;
    /**
     * Slots one role 51 page shows: <b>one whole machine</b> - its own machine slot plus its own
     * {@value #VIOLENT_MOON_PATTERNS} pattern slots. Not {@link #PATTERN_PAGE}: 36 is not a multiple of 28, and a window
     * that wide would cut a machine's pattern area in half - which is the whole point of one page per machine. The page
     * count is therefore the block's machine count and not a division ({@link #pageCount()}).
     */
    public static final int VIOLENT_MOON_PAGE = 1 + VIOLENT_MOON_PATTERNS;
    /** Columns of that pattern grid: the nine a pattern area is laid out in (the port's own constant). */
    public static final int VIOLENT_MOON_COLUMNS = MTEHatchViolentMoonPort.PE_PATTERN_COLUMNS;
    /**
     * Pixels between the machine slot of that page and the pattern grid under it. The machine slot is on a row of its own
     * and this gap keeps the two regions from touching, so a block of 27 wells can never be read as the machine's row.
     */
    private static final int VIOLENT_MOON_GAP = 4;
    /** Header slots of one arcane area page: the workbench slot and the power slot (wand, or the jarred node). */
    public static final int ARCANE_HEADERS = MTEHatchThaumcraftArcanePort.PE_HEADER_SLOTS;
    /** Header slots of one crucible area page: the crucible slot alone. */
    public static final int CRUCIBLE_HEADERS = MTEHatchThaumcraftCruciblePort.PE_HEADER_SLOTS;
    /** The 3x9 ghost pattern slots of one chamber area: 27, the port's own area size on both of them. */
    public static final int CHAMBER_PATTERNS = MTEHatchThaumcraftArcanePort.PE_PATTERN_SLOTS;
    /**
     * Slots one arcane area page shows: {@value #ARCANE_HEADERS} headers plus that area's {@value #CHAMBER_PATTERNS} pattern
     * slots - 29. Not {@link #PATTERN_PAGE}: 36 would cut an area's grid in half, and the area is what a page <i>is</i>.
     */
    public static final int ARCANE_PAGE = ARCANE_HEADERS + CHAMBER_PATTERNS;
    /** Slots one crucible area page shows: {@value #CRUCIBLE_HEADERS} header plus 27 patterns - 28. */
    public static final int CRUCIBLE_PAGE = CRUCIBLE_HEADERS + CHAMBER_PATTERNS;
    /** Columns of that pattern grid: the nine a 3x9 area is laid out in (the port's own column count). */
    public static final int CHAMBER_COLUMNS = MTEHatchThaumcraftArcanePort.PE_PATTERN_COLUMNS;
    /**
     * Pixels between a chamber page's header row and the pattern grid under it - the same 4px role 51 puts under its
     * machine slot, so four 18px rows plus this gap stay inside the 76px page floor {@link #pe$itemsBottom()} keeps and no
     * page height, button bar or player inventory has to move.
     */
    private static final int CHAMBER_HEADER_GAP = 4;

    /**
     * 两个神秘时代核心那一页的形状，全是纯算术：<b>一页几格、哪几格是头部行、每格画在哪里、它指向端口哪个槽</b>。
     *
     * <p>抽出来的原因是这四项曾经各写一份：槽表（{@link #contentCount()}）、页标签（{@link #pe$pageSize()}）、布局
     * （{@link #pe$layoutChamberPage(ContentSlot)}）和绝对槽号（{@link #absoluteOf(int, int)}）。任何一份的头部数写成
     * 另一个族的数，"整页少一格、法杖/缸中节点那一格从来没画出来"就是它的现象：槽表按 28 建、页标签按 27 走，布局里
     * 0 号格独占第一行而 1 号格被挤进样板区。现在这个数由本类一个人算，上面四处都问它，翻页也不会再把它算成别的族。</p>
     *
     * <p>这里不碰任何 Minecraft 类型：全是 {@code static} 方法加 {@code int}，所以 JUnit 不需要游戏就能钉住奥术
     * {@code 29 / 2}、坩埚 {@code 28 / 1}、以及"头部 + 样板 = 页大小"（{@code PEGTHatchChamberPageTest}）。</p>
     */
    public static final class ChamberPage {

        private ChamberPage() {}

        /** 该种页一页的头部槽数：奥术 2（工作台 + 法杖/缸中节点），坩埚 1（坩埚）。 */
        public static int headers(int kind) {
            return kind == KIND_ARCANE_PAGE ? ARCANE_HEADERS : CRUCIBLE_HEADERS;
        }

        /** 头部行下面那 27 格样板区：两族同一个数（端口的一区就是 3x9）。 */
        public static int patterns(int kind) {
            return CHAMBER_PATTERNS;
        }

        /** 该种页一页的格数：{@code 头部 + 样板}，奥术 29、坩埚 28。 */
        public static int pageSize(int kind) {
            return headers(kind) + patterns(kind);
        }

        /** 这一格是不是头部行里的那一格（0..headers-1），而不是样板区的一格。 */
        public static boolean isHeader(int kind, int local) {
            return local >= 0 && local < headers(kind);
        }

        /** 这一格落在第几列：头部格就用网格自己的第 0/1 列，绝不居中、不留额外间隙。 */
        public static int column(int kind, int local) {
            return isHeader(kind, local) ? local : (local - headers(kind)) % CHAMBER_COLUMNS;
        }

        /** 这一格落在第几行：0 是头部行，1..3 是样板区那三行。 */
        public static int row(int kind, int local) {
            return isHeader(kind, local) ? 0 : 1 + (local - headers(kind)) / CHAMBER_COLUMNS;
        }

        /** 这一格的 {@code x}：与网格同一列的位置，头部格与样板格同一个 18px 足迹。 */
        public static int x(int kind, int local) {
            return GRID_X + column(kind, local) * CELL;
        }

        /** 这一格的 {@code y}：头部行压在 {@link #GRID_TOP} 上，样板区再空出 {@link #CHAMBER_HEADER_GAP}。 */
        public static int y(int kind, int local) {
            final int row = row(kind, local);
            return row == 0 ? GRID_TOP : GRID_TOP + CELL + CHAMBER_HEADER_GAP + (row - 1) * CELL;
        }

        /**
         * 这一格指向端口的哪个槽，也就是端口自己的公式：区 {@code p} 的头部槽是 {@code headers*p + local}
         * （奥术 {@code 2p} / {@code 2p+1}，坩埚 {@code p}），样板区首槽是 {@code headers*areas + patterns*p}。
         */
        public static int absolute(int kind, int page, int local, int areas) {
            final int headers = headers(kind);
            if (local < headers) return headers * page + local;
            return headers * areas + patterns(kind) * page + local - headers;
        }

        /**
         * 一族翻页之后的 slot kind。<b>kind 只由族决定，不由页决定</b>——唯一按页变的是角色 45（它的页就是两个端口，
         * 那条分支在 {@code stepPage} 里自己先答）。这里曾经把两个神秘时代核心落进最后的 {@code KIND_PATTERNS}：
         * 翻页之后 {@code slotActive} 的第一句 {@code slotKind != kind} 全假，整页 29 / 28 格一起停到 OFFSCREEN，
         * 左侧一片空白而页头仍写着"区 2/5"。
         */
        public static int pageKind(int family) {
            switch (family) {
                case FAMILY_STOCKING:
                    return KIND_STOCKING;
                case FAMILY_BLOOD_PATTERN:
                    return KIND_BLOOD_PATTERN;
                case FAMILY_VIOLENT_MOON:
                    return KIND_VIOLENT_MOON;
                case FAMILY_ALCHEMY_CHAMBERS:
                    return KIND_ALCHEMY_PATTERNS;
                case FAMILY_ARCANE_CHAMBERS:
                    return KIND_ARCANE_PAGE;
                case FAMILY_CRUCIBLE_CHAMBERS:
                    return KIND_CRUCIBLE_PAGE;
                case FAMILY_INFUSION_CHAMBERS:
                    // 注魔矩阵同样一族一种格子：翻页只移动那 27 格样板区，结构区 11 格每页都在原处。
                    return KIND_INFUSION_PAGE;
                case FAMILY_NODE_ANCHOR:
                case FAMILY_HEAVENLY_RESEARCH:
                    // 角色 55/56 各一格：这一条是“翻页之后格子不落回 KIND_PATTERNS”的那道保险，即使页数恒为 1
                    // （pageCount = 1，箭头自己就是灰的）也必须答对，否则任何一次 stepPage 都会让整页停到 OFFSCREEN。
                    return family == FAMILY_NODE_ANCHOR ? KIND_NODE_ANCHOR : KIND_HEAVENLY_RESEARCH;
                    // 角色 64/65/66 三族各一种格子，页数恒为 1（见 pageCount）。少了这三条它们会落到 KIND_PATTERNS，于是整页的格子全被判成不活动、全停到窗口外。
                case FAMILY_WIRELESS_SEND_BUS:
                    return KIND_WIRELESS_SEND_BUS;
                case FAMILY_MANUAL_FLUID:
                    return KIND_MANUAL_FLUID;
                case FAMILY_WIRELESS_SEND_HATCH:
                    return KIND_WIRELESS_SEND_HATCH;
                default:
                    return KIND_PATTERNS;
            }
        }
    }

    /**
     * Slots of one infusion page's <b>structure region</b>: the matrix, the two absorbing wells and the four stones and
     * four bricks - the port's own {@code PE_PATTERN_START} (9 structure slots + the 2 wells), which is also the first
     * pattern slot of that port. The region is identical on every page, so a structure position <em>is</em> its port slot.
     */
    public static final int INFUSION_STRUCTURE = MTEHatchInfusionMatrixPort.PE_PATTERN_START;
    /** Pattern slots of one infusion page: {@value} - the port's own 9x3 area ({@code PE_PATTERN_PAGE_SLOTS}). */
    public static final int INFUSION_PATTERNS = MTEHatchInfusionMatrixPort.PE_PATTERN_PAGE_SLOTS;
    /** Rows the structure region keeps of its own: the matrix with the two wells, the stones, the bricks. */
    public static final int INFUSION_STRUCTURE_ROWS = 3;
    /** Pages of the pattern area: {@value} - the port's own {@code PE_PAGES}, i.e. 135 patterns 27 at a time. */
    public static final int INFUSION_PAGES = MTEHatchInfusionMatrixPort.PE_PAGES;
    /** Slots one infusion page shows: {@code 11 + 27 = 38}. */
    public static final int INFUSION_PAGE = INFUSION_STRUCTURE + INFUSION_PATTERNS;
    /**
     * Pixels between the structure region and the pattern grid under it - the line between the two, drawn by the GUI on
     * the same rule role 51's machine row and the two aura cores' header row use.
     */
    private static final int INFUSION_STRUCTURE_GAP = 4;

    /**
     * 注魔矩阵那一页的形状，全是纯算术：<b>一页几格、哪几格是结构区、每格画在哪里、它指向端口哪个槽</b>。
     *
     * <p>与 {@link ChamberPage} 分开的原因是这一页<b>不是</b>"头部行 + 9 列网格"：结构区 11 格排在三行里（第 0 行矩阵 +
     * 两个吸收槽共 3 格，第 1 行 4 块奥术石，第 2 行 4 块奥术石砖），挤进 9 列网格会读出"矩阵是第 1 个样板"这种假象。
     * 三组<b>按组</b>摆、不按端口槽号摆：两个吸收槽在端口里是 9/10 号，却与矩阵同在第一行。</p>
     * 槽表（{@link #contentCount()}）、页标签（{@link #pe$pageSize()}）、布局（{@link #pe$layoutInfusionPage}）和绝对
     * 槽号（{@link #absoluteOf(int, int)}）四处都问这一个类，任何一份写错就会少画一格或让结构区跟着翻页乱跳。</p>
     *
     * <p>这里不碰任何 Minecraft 类型：全是 {@code static} 方法加 {@code int}，所以 JUnit 不需要游戏就能钉住
     * {@code 38 / 5}、{@code local 0/10/11/37 -> 0/10/11+27p/37+27p} 与"结构区每页相同"。</p>
     */
    public static final class InfusionPage {

        private InfusionPage() {}

        /** 这一格是不是结构区（{@code 0..10}），而不是本页的样板区。 */
        public static boolean isStructure(int local) {
            return local >= 0 && local < INFUSION_STRUCTURE;
        }

        /**
         * 这一格落在第几列。结构区按<b>组</b>排，<b>不</b>按端口槽号排：第 0 行是矩阵与两个吸收槽（0 / 9 / 10 号槽，
         * 它们在端口里并不相邻），第 1 行是四块奥术石（1..4），第 2 行是四块奥术石砖（5..8）；样板区按 9 列。
         * 槽号从端口自己的常量取，所以端口那 9 格结构槽的次序就是判据，这里不留一个数字。
         */
        public static int column(int local) {
            if (!isStructure(local)) return (local - INFUSION_STRUCTURE) % CHAMBER_COLUMNS;
            if (local == PeInfusionMatrixCore.MATRIX_SLOT) return 0;
            if (local == MTEHatchInfusionMatrixPort.PE_PEDESTAL_SLOT) return 1;
            if (local == MTEHatchInfusionMatrixPort.PE_STABILISER_SLOT) return 2;
            return local < PeInfusionMatrixCore.BRICK_FIRST ? local - PeInfusionMatrixCore.STONE_FIRST
                : local - PeInfusionMatrixCore.BRICK_FIRST;
        }

        /** 这一格落在第几行：0 是矩阵 + 两个吸收槽，1 是四块石，2 是四块砖，{@code 3..5} 是样板区那三行。 */
        public static int row(int local) {
            if (!isStructure(local)) return INFUSION_STRUCTURE_ROWS + (local - INFUSION_STRUCTURE) / CHAMBER_COLUMNS;
            if (local == PeInfusionMatrixCore.MATRIX_SLOT || local == MTEHatchInfusionMatrixPort.PE_PEDESTAL_SLOT
                || local == MTEHatchInfusionMatrixPort.PE_STABILISER_SLOT) {
                return 0;
            }
            return local < PeInfusionMatrixCore.BRICK_FIRST ? 1 : 2;
        }

        /** 这一格的 {@code x}：与 9 列网格同一列的位置，结构格与样板格同一个 18px 足迹。 */
        public static int x(int local) {
            return GRID_X + column(local) * CELL;
        }

        /** 这一格的 {@code y}：结构区三行压在 {@link #GRID_TOP} 上，样板区再空出 {@link #INFUSION_STRUCTURE_GAP}。 */
        public static int y(int local) {
            final int row = row(local);
            if (row < INFUSION_STRUCTURE_ROWS) return GRID_TOP + row * CELL;
            return GRID_TOP + INFUSION_STRUCTURE_ROWS * CELL + INFUSION_STRUCTURE_GAP
                + (row - INFUSION_STRUCTURE_ROWS) * CELL;
        }

        /**
         * 这一格指向端口的哪个槽：结构区每页相同、共用，所以局内号就是端口槽号；样板区首槽是
         * {@code INFUSION_STRUCTURE + 27 * page}（端口自己的 {@code PE_PATTERN_START}）：
         * {@code local < 11 -> local}，{@code local >= 11 -> 11 + 27 * page + (local - 11)}。
         */
        public static int absolute(int page, int local) {
            if (isStructure(local)) return local;
            return INFUSION_STRUCTURE + INFUSION_PATTERNS * page + local - INFUSION_STRUCTURE;
        }
    }

    /** Patterns per page: 9 columns times 4 rows. */
    public static final int PATTERN_PAGE = 36;
    /** Stocking item slots per page: 16, so the 64 type block is 4 pages and the 256 type block 16 - no block of the line carries a 16 type row since wave 25. */
    public static final int STOCKING_PAGE = 16;
    /** Rows of the read-only fluid block under that grid: entries past these are summed up by one "+K more" row. */
    public static final int FLUID_LINES = 4;
    /** The port's shared not-consumed catalogue (port:129 {@code PE_SHARED_SLOTS}). */
    public static final int SHARED_SLOTS = 81;
    /** 共享 9×9 的列数：{@link #SHARED_SLOTS} 排成 9 行 9 列，共享电路格就贴在这一网格的右侧。 */
    public static final int SHARED_COLUMNS = 9;
    /**
     * 角色 1 共享页上的<b>额外一格</b>：方块级共享电路槽（{@code MTEHatchPatternInputPort#pe$circuitSlot()} 就是
     * {@code patternCount}，逻辑上紧贴共享 9×9 之前）。它单独占一格、排在共享页 content 槽的末尾，所以
     * {@link #SHARED_SLOTS} 那 81 格的 local→absolute 映射一格都没动。
     */
    public static final int SHARED_CIRCUIT_SLOTS = 1;
    /** The port's nine not-consumed slots per pattern (port:125 {@code PE_PER_PATTERN_SLOTS}). */
    public static final int PER_PATTERN_SLOTS = 9;
    /** Content slots of the pattern family in front of the player inventory: patterns, then shared, then per-pattern. */
    public static final int CONTENT_SLOTS = PATTERN_PAGE + SHARED_SLOTS + SHARED_CIRCUIT_SLOTS + PER_PATTERN_SLOTS;

    private static final int CELL = 18;
    private static final int GRID_X = 8;
    private static final int GRID_TOP = 44;
    /** Distance from the bottom of the item grid to the top of the fluid block of the stocking page. */
    private static final int FLUID_GAP = 4;
    /** Distance from the top of that block to its first row: the header line and the count sit in between. */
    private static final int FLUID_HEADER = 13;
    /** Pixels of one row of that block: one text line and its spacing. */
    private static final int FLUID_LINE = 18;
    /** Rows of role 3's parameter block: the cap multiplier, the declaration interval and the per-slot minimum. */
    public static final int STOCK_PARAM_ROWS = 3;
    /** Distance from the bottom of the fluid block to the first parameter row. */
    private static final int PARAM_GAP = 6;
    /** Pixels of one parameter row: the text field and its spacing. */
    private static final int PARAM_ROW = 20;
    /** Width of the label column of that block; the field starts right of it. */
    private static final int PARAM_LABEL_WIDTH = 150;
    /**
     * 角色 55 的控制块：两行按钮（五种类别加“应用”、五个开关）加三行文字（两行“依赖不满足的原因”与一行说明）。
     * 整块固定 {@value #NODE_BLOCK_HEIGHT} 高，所以页高不随“现在有几个开关灰着”而变——一行按钮 22px，一行文字 11px。
     */
    private static final int NODE_GAP = 6;
    private static final int NODE_ROW = 22;
    /** 一行文字的高度：两行原因与一行说明就是 3 * 11 = 33。 */
    private static final int NODE_TEXT = 11;
    /** 控制块的整块高度：两行按钮 + 三行文字。 */
    public static final int NODE_BLOCK_HEIGHT = 2 * NODE_ROW + 3 * NODE_TEXT;
    /** 角色 56 的源质块：三行（每行两种原初源质）加一行说明。 */
    private static final int ASPECT_ROW = 14;
    public static final int ASPECT_ROWS = 4;

    /**
     * 角色 57/58 的控制带：一行是六个页签，下面 {@link #BEE_ROWS} 行归当前页签的控件。高度写死在这里（而不是按当前
     * 页签算），因为窗口高度必须与「端口建没建出来」「哪个页签在看」都无关——与 {@link #NODE_BLOCK_HEIGHT} 同一条
     * 规则，见 {@link #pe$beeReserved()}。
     */
    private static final int BEE_GAP = 6;
    private static final int BEE_TAB_ROW = 20;
    private static final int BEE_ROW_GAP = 4;
    private static final int BEE_ROW_STRIDE = 20;
    /**
     * 控件行的行数：第 2 页签那 13 个六态选择器排成两列七行，是全族最多的一页（右列第七行再坐蜂型），第八行给 D14 的
     * 杂交结果选择器用——它只在候选数 ≥2 时才可见，但这一行是<b>按族</b>留的：窗口高度不能随候选数、端口建没建出来或
     * 当前看哪个页签而变，否则页会在打开的一瞬间跳一下（与 {@link #NODE_BLOCK_HEIGHT} 同一条规则）。
     */
    public static final int BEE_ROWS = 8;
    public static final int BEE_BAND_HEIGHT = BEE_TAB_ROW + BEE_ROW_GAP + BEE_ROWS * BEE_ROW_STRIDE;
    /** 控件带的两列：每列一个选择器 / 一行名字加两个箭头，列宽由 {@link #beeColumnWidth()} 算。 */
    public static final int BEE_COLUMNS = 2;
    private static final int BEE_COLUMN_GAP = 4;
    /** 十格与九格都排成 5 列：两行就画完，槽表本身与页签无关（两行的槽号见端口自己的 PE_SLOT_*）。 */
    public static final int BEE_SLOT_COLUMNS = 5;
    /**
     * 两行的 C 槽（输出）：端口自己把造好的那只蜂写进这一格，玩家往里放什么都是白放，所以这里整格拒收。
     *
     * <p>端口那一侧 {@code PE_SLOT_A}..{@code PE_SLOT_C} 是 private 常量，问不到，于是这个下标取的是
     * {@code docs/bee-wave-plan.md} 第 3 节的槽位表（0/1 是两条载体槽，2/3/4 是 A/B/C，红物质那一行再跟一个 D）；
     * 能问的都去问端口本身——D 槽走 {@code pe$dSlot()}，两列走 {@code pe$dupeSlot*} / {@code pe$sixSlot*}。</p>
     */
    private static final int BEE_SLOT_OUTPUT = 4;
    /** 角色 55 的五个开关在 {@link #nodeBits} 里的位。 */
    public static final int NODE_BIT_REFINED = 1;
    public static final int NODE_BIT_CHARGED = 2;
    public static final int NODE_BIT_STABILISED = 4;
    public static final int NODE_BIT_ADVANCED = 8;
    /** 视界半径是否<b>不是</b>原生 16：这一位只说"有人在管这一格"，半径的数值走 {@link #BAR_NODE_RADIUS}。 */
    public static final int NODE_BIT_RADIUS = 16;
    /** 绑定的是<b>充能节点</b>（无限源质）：两个稳定器开关与视界半径在它上面都没有意义，页上据此置灰。 */
    public static final int NODE_BIT_ENERGIZED = 32;
    private static final int PARAM_FIELD_WIDTH = 100;
    private static final int PARAM_FIELD_HEIGHT = 16;
    /**
     * Ticks between two pushes of the fluid summary. Ten ticks is half a second, so a change on the server reaches the
     * window inside the one second the page promises - and an unchanged buffer costs no packet at all.
     */
    private static final int FLUID_SYNC_TICKS = 10;
    /**
     * 一份蜂巢快照推出去之后还要重推多久、两次之间隔几拍。<b>第一份会丢，而且丢了就永远补不上</b>：服务端在容器换进来
     * 的那一拍就推，客户端这一侧的 {@code player.openContainer} 可能还是上一个窗口，{@code BeeHandler} 按窗口号把这种包
     * 丢在地上；而"没变就不发"的对照物已经记下了这一份，静止的蜂巢不会自己再推第二次。二十拍、每五拍一格，所以一份
     * 快照最多再发四包，计数归零就彻底停手——不是每拍一包。
     */
    private static final int BEE_RESEND_TICKS = 20;
    private static final int BEE_RESEND_GAP = 5;
    /**
     * The player inventory's <b>default</b> place: to the right of the grid, level with its top - the 9x9 shared page then
     * still fits a 240 unit screen.
     *
     * <p><b>It is only the default now.</b> A grid wider than the {@value #INV_COLUMNS} columns the inventory occupies runs
     * into this column: eleven columns put the grid's right edge at {@code 8 + 11 * 18 = 206}, past the inventory's left
     * edge at {@code 178}, and both grids that wide (role 2's 121 manual slots and role 64's 121 send slots) are taller
     * than the inventory's top row as well. That overlap is what the player photographed. The three positions are therefore
     * read through {@link #invX()} / {@link #invTop()} / {@link #hotbarTop()}, which move the inventory <b>under</b> the
     * grid on those pages and answer these very numbers on every other family - no other page moves by a pixel.</p>
     */
    private static final int INV_X = GRID_X + 9 * CELL + 8;
    private static final int INV_TOP = GRID_TOP;
    private static final int HOTBAR_TOP = GRID_TOP + 58;
    /** The inventory's own column count: vanilla's 9x3 block plus the hotbar, independent of the grid's columns. */
    private static final int INV_COLUMNS = 9;
    /** Gap between the grid's last row and the inventory when the inventory moves under it: one well's border fits here. */
    private static final int INV_BELOW_GAP = 6;
    /** Where an inactive page's slots are parked: off the window, so neither hover nor a drag can reach them. */
    private static final int OFFSCREEN = -2000;

    private static final int BAR_KIND = 0;
    private static final int BAR_PAGE = 1;
    private static final int BAR_PATTERN = 2;
    private static final int BAR_MATCH = 3;
    private static final int BAR_PERCENT = 4;
    /**
     * Role 8's lock does not fit one progress bar: the value reaches {@code Integer.MAX_VALUE}, which does not survive a
     * 16 bit channel. It travels as two 16 bit halves instead, and both halves are masked as <b>unsigned</b> on the
     * reading side, so a half that arrived as a negative {@code short} still reassembles - which is why the two ids below
     * exist instead of one.
     */
    private static final int BAR_LOCK_TICKS_LO = 5;
    private static final int BAR_LOCK_TICKS_HI = 6;
    /** Which of role 8's parameters the block keeps, and therefore which ones the page may edit. */
    private static final int BAR_MAINT_EDIT = 7;
    /** Role 8's lock switch as {@code 0} or {@code 1}; a third bar, because a boolean has no other channel. */
    private static final int BAR_LOCK = 8;
    /**
     * First id of the slot group codes of role 3's page: {@code BAR_CODE_BASE + local} carries the group of the local slot
     * {@code local} of the page on screen, one bar per slot ({@value #STOCKING_PAGE} of them). A group is
     * {@code 0..MTEHatchStockingInputPort.PE_GROUPS - 1}, which fits one bar - the reason role 8's lock needs two bars
     * above and this needs one. The ids sit well clear of the eight single-value bars.
     */
    private static final int BAR_CODE_BASE = 100;

    /**
     * The three parameters of role 3's page travel on the same request channel as the page turns
     * ({@link PEGTHatchNetwork#requestPage}), under op codes of this class: the numbers are typed by the player, so they
     * are <b>text</b>, and that channel is the one that already carries a string to the server. A request is answered the
     * way every other one is - the server validates, clamps, writes the block and pushes the value it really stored back
     * through the bars below.
     */
    public static final byte PE_STOCK_MULTIPLIER = 0x20;
    public static final byte PE_STOCK_REFRESH = 0x21;
    public static final byte PE_STOCK_MIN = 0x22;

    /**
     * The same channel for role 8's two typed numbers: the multiplier of the first row and the lock's tick count of the
     * third. They are text for the same reason role 3's three are - the player types them - and they are answered the
     * same way: {@link #pe$applyRequest} parses, the block's own setter clamps to this tier's range, and the value that
     * comes back through the bars replaces whatever was typed. The stepped operations
     * ({@link PEGTHatchNetwork#PE_PARAM_PERCENT}, {@link PEGTHatchNetwork#PE_PARAM_LOCK_TICKS}) stay, so a client that
     * still sends a step keeps working.
     */
    public static final byte PE_PARAM_PERCENT_TEXT = 0x23;
    public static final byte PE_PARAM_LOCK_TEXT = 0x24;

    /**
     * Bars of role 3's three parameters. A bar carries 16 bits (see {@link #BAR_LOCK_TICKS_LO}), so the {@code long}
     * multiplier travels as three halves - 48 bits, which is what {@code 1..4294967296} needs - and the per-slot minimum as
     * two. The declaration interval fits one ({@link GTHatchConfig#MAX_STOCKING_REFRESH} is 65535).
     */
    private static final int BAR_STOCK_CAP_LO = 9;
    private static final int BAR_STOCK_CAP_MID = 10;
    private static final int BAR_STOCK_CAP_HI = 11;
    private static final int BAR_STOCK_REFRESH = 12;
    private static final int BAR_STOCK_MIN_LO = 13;
    private static final int BAR_STOCK_MIN_HI = 14;
    /**
     * Why the page last refused or corrected an input, as one of the {@code STOCK_STATUS_*} codes below. It rides the bar
     * channel the three settings next to it already use, so a reason the player has to read costs no new packet type.
     */
    private static final int BAR_STOCK_STATUS = 15;
    /**
     * 角色 55 的窗口状态：<b>选中的</b>类型（-1 表示还没选）、节点<b>当前</b>的类型（-1 表示这一侧还不知道）、
     * 五个开关合成的一位集（{@code NODE_BIT_*}）。选中值必须由服务端回来，否则高亮的与真正会被应用的可能不是同一行。
     */
    private static final int BAR_NODE_SELECT = 16;
    private static final int BAR_NODE_TYPE = 17;
    private static final int BAR_NODE_BITS = 18;
    /** 视界半径的<b>数值</b>（0..32）：位集里只有"是不是 16"，数字本身必须自己走一条。 */
    private static final int BAR_NODE_RADIUS = 25;
    /**
     * 角色 56 的六种原初源质在节点上的存量：{@code BAR_NODE_ASPECT_BASE + i}，顺序同
     * {@code PeThaumcraftNodeLink#PE_PRIMAL}。六条各占一个进度条，是“代价与存量”那六行唯一的来源。
     */
    private static final int BAR_NODE_ASPECT_BASE = 19;
    /**
     * 角色 54 两个吸收槽的计数，<b>服务端权威</b>：客户端那一份端口是块自己的副本，槽里的物品不过线，它的计数器
     * 永远是 0，所以页上那两个数字只能走这两条进度条。两个上限（{@code 49} / {@code 1024}）都装得下一个 short。
     */
    private static final int BAR_INFUSION_PEDESTALS = 26;
    private static final int BAR_INFUSION_STABILISERS = 27;
    /**
     * 两次计数推送之间的 tick 数：吸收是每 tick 的，但页上的数字一秒更新一次就够——每 tick 发包只换来看不出差别的
     * 流量；{@code 20} 也是块自己那条状态镜像的节拍。
     */
    private static final int INFUSION_SYNC_TICKS = 20;
    /** The codes of {@link #stockStatus}: 0 is "nothing to say", which is also what a window that has just opened holds. */
    private static final int STOCK_STATUS_NONE = 0;
    private static final int STOCK_STATUS_BAD_INPUT = 1;
    private static final int STOCK_STATUS_CLAMPED = 2;

    /** 16 bit halves of the lock, see {@link #BAR_LOCK_TICKS_LO}: read unsigned on both sides. */
    private static final int LOCK_LOW_MASK = 0xFFFF;

    /** Edit mask bits of {@link #BAR_MAINT_EDIT}. */
    public static final int EDIT_PERCENT = 1;
    /** The lock switch and its tick count: one bit, because only the celestial block carries either of them. */
    public static final int EDIT_LOCK = 2;

    private final EntityPlayer player;
    private final MTEHatchProjectEBase host;
    /** Which pages this window reaches; fixed for the life of the window (see the class doc). */
    private final int family;
    /** The port role 1's three pages read and write; null outside {@link #FAMILY_PATTERN}. */
    private final MTEHatchPatternInputPort pattern;
    /** The port role 2's page reads and writes; null outside {@link #FAMILY_MANUAL}. */
    private final MTEHatchManualInputPort manual;
    /** The port role 3's page reads and writes; null outside {@link #FAMILY_STOCKING}. */
    private final MTEHatchStockingInputPort stocking;
    /**
     * Role 40's item group; null outside {@link #FAMILY_BLOOD_INPUT} and null on a block that carries the star crushing
     * row instead - the two rows share one family and one page shape, and {@link PEGTHatchGuiHandler#pe$starRow} decides
     * which port that family reads.
     */
    private final MTEHatchBloodInputPort bloodInput;

    /** 这一页是不是碎星祭品总线（同一个族里的另一个端口），标题与文案据此区分。 */
    public boolean pe$isStarRow() {
        return starInput != null;
    }
    /** {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}'s offering bus; null everywhere {@link #bloodInput} may be set. */
    private final MTEHatchStarInputPort starInput;
    /** Role 41's pattern group; null outside {@link #FAMILY_BLOOD_PATTERN}. */
    private final MTEHatchBloodPatternPort bloodPattern;
    /** Role 50's material group; null outside {@link #FAMILY_DAISY_FIELD}. */
    private final MTEHatchDaisyFieldPort daisy;
    /** Role 51's machine slots and their pattern areas; null outside {@link #FAMILY_VIOLENT_MOON}. */
    private final MTEHatchViolentMoonPort violentMoon;
    /**
     * Role 45's <b>two</b> material ports; null outside {@link #FAMILY_ENDOFLAME_PORTS}. Unlike every port above there
     * are two in one family, and the page decides which of them a page addresses - see {@link #pe$pageSize()}.
     */
    private final MTEHatchBotaniaManaPort fuelPort;
    private final MTEHatchBotaniaManaPort cellPort;
    /**
     * Roles 47/48's ghost pattern area; null outside {@link #FAMILY_ALCHEMY_CHAMBERS}. <b>One</b> port for both rows - the
     * block creates it and its area count is the block's - so this family has no {@code pe$starRow} style choice to make.
     */
    private final MTEHatchAlchemyPatternPort alchemy;
    /** The row of that chamber (47 or 48), so the page can name the tier it shows; null outside that family. */
    private final HatchRole chamberRole;
    /** Role 49's ten real item slots; null outside {@link #FAMILY_GAIA_NIGHTMARE}. */
    private final MTEHatchGaiaNightmarePort gaia;
    /** Roles 61/62's five slots (one specimen + four ghost dishes); null outside {@link #FAMILY_BIOVAT}. */
    private final PeBioVatPort bioVat;
    /** {@link HatchRole#AURA_CORE_ARCANE}'s areas; null outside {@link #FAMILY_ARCANE_CHAMBERS}. */
    private final MTEHatchThaumcraftArcanePort arcane;
    /** {@link HatchRole#AURA_CORE_CRUCIBLE}'s areas; null outside {@link #FAMILY_CRUCIBLE_CHAMBERS}. */
    private final MTEHatchThaumcraftCruciblePort crucible;
    /**
     * {@link HatchRole#INFUSION_MATRIX_CELESTIAL}'s structure region and its 135 patterns; null outside
     * {@link #FAMILY_INFUSION_CHAMBERS}. One port, so this family has no {@code pe$starRow} style choice to make.
     */
    private final MTEHatchInfusionMatrixPort infusion;
    /** 角色 55 的端口：一格销毁槽加五个状态位；{@link #FAMILY_NODE_ANCHOR} 之外为 null。 */
    private final MTEHatchNodeAnchorPort nodeAnchor;
    /** 角色 56 的端口：一格研究笔记加那 27 格幽灵样板；{@link #FAMILY_HEAVENLY_RESEARCH} 之外为 null。 */
    private final MTEHatchHeavenlyResearchPort heavenly;
    /**
     * 角色 57/58 的蜂巢仓（{@link MTEHatchProjectEBase#pe$beePortIfAny()}）；{@link #FAMILY_BEE} 之外为 null。
     *
     * <p><b>这一个端口，两条角色。</b>两个蜂巢仓一个方块只带一个（{@link #pe$beeRole()} 按支持位答是哪一条），所以这一族
     * 没有 {@code pe$starRow} 那样的二选一；页的形状（槽数、按钮带）仍然只问方块，不问端口到没到。</p>
     */
    private final MTEHatchBeePort bee;
    /** 角色 64 的端口（无线发送总线，121 格物品缓存）：本页是它上面一个窗口。 */
    private final MTEHatchWirelessSendPort sendBus;
    /** 人工输入仓或人工输入总成的流体端口。 */
    private final MTEHatchManualFluidInputPort manualFluid;
    /** 角色 66 的端口（人工发送仓，25 罐 × 12,800,000 mB）。 */
    private final MTEHatchWirelessSendHatchPort sendHatch;
    /**
     * 流体页每罐的状态：服务端只从端口读（{@link #pe$syncFluidCells()}），客户端只从进度条写
     * （{@link #pe$applyFluidCellBar}）——端口不是方块，它的罐不过线，所以页上的数字必须走页自己的状态通道。
     */
    private final int[] fluidCellIds;
    private final long[] fluidCellAmounts;
    /** 服务端最后推出去的那一组值："没变就不发包"的对照物，初值 -1 迫使第一拍必推。 */
    private final int[] sentFluidCellIds;
    private final long[] sentFluidCellAmounts;
    /** 流体格的推送节拍（{@link #FLUID_SYNC_TICKS}）；点击之后清零，于是下一次 detectAndSendChanges 立刻读端口。 */
    private int fluidCellTickdown;
    private static final int BAR_FLUID_CLICK_RECEIPT = 28;
    private static final int BAR_INPUT_VIEW_HIGH = 29;
    private static final int BAR_INPUT_VIEW_LOW = 30;
    private static final int BAR_INPUT_CIRCUIT = 31;
    private static final java.util.concurrent.atomic.AtomicInteger NEXT_INPUT_VIEW =
        new java.util.concurrent.atomic.AtomicInteger();
    private int inputView;
    private int inputViewHigh;
    private final HatchRole inputCircuitRole;
    private int inputCircuit = -1;
    private int sentInputCircuit = -2;
    private boolean awaitingFluidReceipt;
    private boolean wroteAfterReceiptRequest;
    /** 上面那个端口答出来的格子标签（{@link #pe$beeSlotTag}），第一次问到时建一次：端口是 final，建一次就够。 */
    private String[] beeTags;
    /** 服务端：最后推给这个窗口的那一份快照，"没变就不发包"的对照物（{@link #pe$syncBee()}）；null 迫使先推一次。 */
    private PEGTHatchNetwork.BeeSnapshot beeSent;
    /** 快照还可以重推几拍（{@link #BEE_RESEND_TICKS}）；归零之后"没变就不发"重新说了算。 */
    private int beeResendTicks;
    /**
     * 页上显示的那一份蜂巢快照：服务端推完自己存一份，客户端由 {@link #pe$applyBeeSnapshot} 从消息里写。
     *
     * <p>{@code volatile} 与 {@code final} 字段的理由同日 {@link #fluidSummary}：netty 线程写、绘制线程读，整个对象一次
     * 替换，从不就地改。</p>
     */
    private volatile PEGTHatchNetwork.BeeSnapshot beeView = PEGTHatchNetwork.BeeSnapshot.EMPTY;
    /**
     * 角色 55 页上<b>选中的</b>类型（{@code PeNodeAnchorCore#PE_TYPES} 的下标），-1 表示还没选。
     * 只有 {@code PE_NODE_TYPE_APPLY} 会把它交给端口——这是“列表选中 + 应用”两段式的第一段。
     */
    private int nodeSelect = -1;
    /** 节点<b>当前</b>的类型下标，-1 表示这一侧还不知道；客户端只从 {@link #updateProgressBar} 更新。 */
    private int nodeTypeView = -1;
    /** 五个开关合并的位集，见 {@code NODE_BIT_*}；客户端同样只从进度条更新。 */
    private int nodeBits;
    /** 视界半径的数值，0..32；默认 {@code PeNodeAnchorCore#PE_RADIUS_NATIVE}。客户端只从进度条更新。 */
    private int nodeRadius = PeNodeAnchorCore.PE_RADIUS_NATIVE;
    /** 六种原初源质在节点上的存量，顺序同 {@code PeThaumcraftNodeLink#PE_PRIMAL}；没有节点就是 0。 */
    private final int[] nodeAspects = new int[PeThaumcraftNodeLink.PE_PRIMAL.length];
    /** 服务端最后推给这一侧的值，用来“没变就不发包”。 */
    private int sentNodeSelect = -1;
    private int sentNodeTypeView = -2;
    private int sentNodeBits = -1;
    private int sentNodeRadius = -1;
    private final int[] sentNodeAspects = new int[PeThaumcraftNodeLink.PE_PRIMAL.length];
    /** Content slots of <i>this</i> window, in front of the player inventory; fixed when the window is built. */
    private final int contentSlots;
    private final int x;
    private final int y;
    private final int z;

    private int kind;
    private int page;
    private int patternIndex;
    private int matchIndex = -1;

    /** Role 8's parameters as this window shows them: server owned, mirrored to the client by the bars above. */
    private int maintenancePercent;
    private int maintenanceLockTicks;
    /** 0 or 1: the lock switch, kept as an int because that is what travels through the bar channel. */
    private int maintenanceLock;
    private int maintenanceEdit;
    /** One warning line per window for an out of range role 8 request; see {@link #pe$warnClamp}. */
    private boolean maintenanceClampWarned;

    /**
     * Server side: ticks left until the next fluid push, and the summary last pushed, so a buffer that did not change
     * costs no packet.
     */
    private int fluidSyncTickdown;
    private String[] sentFluidNames;
    private int[] sentFluidAmounts;
    private int sentFluidTotal = -1;
    /**
     * Client side: the last summary the server pushed. One immutable object, replaced as a whole and never mutated -
     * it is written on the netty thread and read on the draw thread, which is what {@code volatile} and the final
     * fields of {@link PEGTHatchNetwork.FluidSummary} are for.
     */
    private volatile PEGTHatchNetwork.FluidSummary fluidSummary = PEGTHatchNetwork.FluidSummary.EMPTY;

    private int sentKind = -1;
    private int sentPage = -1;
    private int sentPattern = -1;
    private int sentMatch = -1;
    private int sentPercent = -1;
    private int sentLockTicks = -1;
    private int sentLock = -1;
    private int sentEdit = -1;

    /**
     * Client side: the group of each of the {@value #STOCKING_PAGE} slots of the page on screen, as the server last pushed
     * it ({@link #updateProgressBar}). The page draws its digits from here - the client's copy of the port has no codes,
     * because a port is not a tile and its NBT never crosses the wire.
     */
    private final int[] codes = new int[STOCKING_PAGE];
    /** Server side: the codes already pushed, so a page that did not change costs no packet; -1 forces a push. */
    private final int[] sentCodes = new int[STOCKING_PAGE];
    /** Which page {@link #sentCodes} describes; a page move has to push all of it again. */
    private int codesPage = -1;

    /**
     * Role 3's three page parameters as this window shows them: the "x int32" multiplier, the declaration interval in ticks
     * and the least amount one slot exposes. Server side they are the port's own values (which fall back to the config), and
     * the client's copies move only in {@link #updateProgressBar}.
     */
    private long stockMultiplier;
    private int stockRefresh;
    private int stockMin;
    /** What the server last pushed; a sentinel forces the push after a rejected or clamped input. */
    private long sentStockMultiplier = -1L;
    private int sentStockRefresh = -1;
    private int sentStockMin = -1;
    /**
     * Why the page last refused or corrected an input, as one of the {@code STOCK_STATUS_*} codes: the page itself prints
     * it ({@link #pe$stockStatusKey()}) and chat stays empty. Server side the three apply methods write it, and the
     * client's copy moves only in {@link #updateProgressBar}.
     */
    private int stockStatus;
    /** What the server last pushed; -1 forces the push, exactly like the sentinels above. */
    private int sentStockStatus = -1;

    /**
     * 角色 54 两个吸收槽的计数：客户端只从 {@link #updateProgressBar} 更新，服务端只从端口读
     * （{@link #pe$syncInfusionCounters}）。页上的 {@code 49/49} 与 {@code 0/1024} 就是这两个数。
     */
    private int infusionPedestals;
    private int infusionStabilisers;
    /** 服务端最后推给这一侧的两个数，用来“没变就不发包”；-1 迫使窗口打开时先推一次。 */
    private int sentInfusionPedestals = -1;
    private int sentInfusionStabilisers = -1;
    /** 服务端：离下一次读端口还有多少 tick，见 {@link #INFUSION_SYNC_TICKS}。 */
    private int infusionSyncTickdown;

    private final ContentSlot[] content;

    public PEGTHatchPatternContainer(EntityPlayer player, MTEHatchProjectEBase host, int family, int x, int y, int z) {
        this.player = player;
        this.host = host;
        this.family = family;
        this.x = x;
        this.y = y;
        this.z = z;
        // The handler created the port of this family before it built the container (see PEGTHatchGuiHandler); the
        // "if any" getters keep a client that raced its own description packet from throwing here.
        this.pattern = family == FAMILY_PATTERN ? host.pe$patternPortIfAny() : null;
        this.manual = family == FAMILY_MANUAL ? host.pe$manualInputPortIfAny() : null;
        this.stocking = family == FAMILY_STOCKING ? host.pe$stockingInputPortIfAny() : null;
        // 同一个族两种端口：块支持碎星那一条就解析祭品总线，否则解析祭坛输入（判据与客户端建端口的那一处是同一个）。
        final boolean starRow = family == FAMILY_BLOOD_INPUT && PEGTHatchGuiHandler.pe$starRow(host);
        this.bloodInput = family == FAMILY_BLOOD_INPUT && !starRow ? host.pe$bloodInputPortIfAny() : null;
        this.starInput = starRow ? host.pe$starInputPortIfAny() : null;
        this.bloodPattern = family == FAMILY_BLOOD_PATTERN ? host.pe$bloodPatternPortIfAny() : null;
        // 角色 50 的料槽端口与别的族无关：这一族只解析它自己那一个，所以没有 pe$starRow 那样的二选一。
        this.daisy = family == FAMILY_DAISY_FIELD ? host.pe$daisyMaterialPortIfAny() : null;
        // 角色 51 与角色 50 同形：一族只解析它自己那一个端口。天界档虽然还带着角色 41，但那是另一族、另一个 id。
        this.violentMoon = family == FAMILY_VIOLENT_MOON ? host.pe$violentMoonPortIfAny() : null;
        // 角色 45 是一族两个端口：两页各读一个，所以两个都在这里解析（判据与 pe$ensurePort 建的那两个一致）。
        this.fuelPort = family == FAMILY_ENDOFLAME_PORTS ? host.pe$fuelPortIfAny() : null;
        this.cellPort = family == FAMILY_ENDOFLAME_PORTS ? host.pe$cellPortIfAny() : null;
        // 角色 47/48 两行一个端口（区数由方块决定），所以这一族只有一个候选：不存在二选一。
        this.alchemy = family == FAMILY_ALCHEMY_CHAMBERS ? host.pe$alchemyPortIfAny() : null;
        // 两个神秘时代核心同样一族一个端口：区数记在端口上（方块建端口时就定了），所以这一族没有二选一，也不需要问方块。
        this.arcane = family == FAMILY_ARCANE_CHAMBERS ? host.pe$arcanePortIfAny() : null;
        this.crucible = family == FAMILY_CRUCIBLE_CHAMBERS ? host.pe$cruciblePortIfAny() : null;
        // 角色 54 同样一族一个端口：11 格结构区与 5 页样板都在它上面，没有第二个候选。
        this.infusion = family == FAMILY_INFUSION_CHAMBERS ? host.pe$infusionPortIfAny() : null;
        // 角色 55/56 各自一族一个端口：一格加一块控制、九格加六行源质，都没有第二个候选。
        this.nodeAnchor = family == FAMILY_NODE_ANCHOR ? host.pe$nodeAnchorPortIfAny() : null;
        this.heavenly = family == FAMILY_HEAVENLY_RESEARCH ? host.pe$heavenlyPortIfAny() : null;
        // 角色 57/58 一族一个端口：方块支持哪一条蜂巢行就由 {@link #pe$beeRole()} 答，端口也只有一个候选。
        this.bee = family == FAMILY_BEE ? host.pe$beePortIfAny() : null;
        // 打开页面时先把节点现在的类型读进来：页一出现就高亮“当前是哪一种”，而不是等第一次点选。客户端这一侧
        // 通常读不到（绑定在服务端），于是 -1 = 未知，等进度条把它换成真的。
        this.nodeTypeView = nodeAnchor == null ? -1 : pe$typeIndexOf(nodeAnchor.pe$nodeType(pe$hostWorld()));
        this.nodeBits = pe$nodeBitsOf();
        this.nodeRadius = nodeAnchor == null ? PeNodeAnchorCore.PE_RADIUS_NATIVE : nodeAnchor.pe$viewRadius();
        // 页标题要说出这一个是哪个仓：端口记着它被建给哪一行；客户端还没建出端口时问方块自己的答案。
        this.chamberRole = family != FAMILY_ALCHEMY_CHAMBERS ? null
            : alchemy == null ? host.pe$alchemyRole() : alchemy.pe$role();
        // 角色 49 同样一族一个端口：十格真物品，没有第二个候选。
        this.gaia = family == FAMILY_GAIA_NIGHTMARE ? host.pe$gaiaPortIfAny() : null;
        // 角色 61/62 一族一个端口：五个格既是放射材料也是四个幽灵皿，语义由端口自己分。
        this.bioVat = family == FAMILY_BIOVAT ? host.pe$bioVatPortIfAny() : null;
        // 波次 25 的三行各一个端口、各一族，没有二选一。用创建型 getter：开页那一刻端口可能还没被结构检查建出来
        // （门禁 PEGTHatchGuiHandler#pe$mayOpen 本来也先建它），而客户端那一侧建的是同一个对象。
        this.sendBus = family == FAMILY_WIRELESS_SEND_BUS ? pe$sendBusPort(host) : null;
        final boolean combinedManual = family == FAMILY_MANUAL && manual != null
            && host.pe$manualFluidSlots() > 0 && !host.pe$supportsRole(HatchRole.MANUAL_FLUID_INPUT);
        this.manualFluid = family == FAMILY_MANUAL_FLUID || combinedManual ? host.pe$manualFluidInputPort() : null;
        final HatchRole inputRole = switch (family) {
            case FAMILY_MANUAL -> HatchRole.MANUAL_INPUT_4X4;
            case FAMILY_MANUAL_FLUID -> HatchRole.MANUAL_FLUID_INPUT;
            case FAMILY_STOCKING -> HatchRole.DUAL_INPUT_ME;
            default -> null;
        };
        inputCircuitRole = inputRole != null && host.pe$hasInputCircuit(inputRole) ? inputRole : null;
        if (player instanceof EntityPlayerMP && pe$guardedInputView()) pe$advanceInputView();
        this.sendHatch = family == FAMILY_WIRELESS_SEND_HATCH ? pe$sendHatchPort(host) : null;
        // 角色 45 的第 0 页是燃料仓，但只有那个仓真的在时：只剩格子仓时第 0 页就是格子仓，否则会开出一页空白。
        this.kind = family == FAMILY_ENDOFLAME_PORTS ? pe$endoflameKindAt(0) : kindOf(family);
        this.contentSlots = contentCount();
        // Read from the block here, then only ever written by the server: the client's copy of the tile may lag a
        // description packet behind, and these numbers drive an edit, not a display.
        this.maintenancePercent = host.pe$maintenancePercent();
        this.maintenanceLockTicks = host.pe$maintenanceLockTicks();
        this.maintenanceLock = host.pe$maintenanceLock() ? 1 : 0;
        this.maintenanceEdit = editMask();
        // Role 3's three settings: the server reads the port, a client reads the config and is corrected by the first bar the
        // server pushes (a port is not a tile, so its NBT never crosses the wire).
        this.stockMultiplier = stocking == null ? GTHatchConfig.stockingCapMultiplier() : stocking.pe$capMultiplier();
        this.stockRefresh = stocking == null ? GTHatchConfig.stockingRefreshTicks() : stocking.pe$refreshTicks();
        this.stockMin = stocking == null ? GTHatchConfig.stockingMinPerSlot() : stocking.pe$minPerSlot();
        // 流体页的每罐状态：服务端从端口读（pe$syncFluidCells），客户端只从进度条来——端口不是方块，它的罐不过线。
        final int fluidCells = pe$fluidCellTotal();
        this.fluidCellIds = new int[fluidCells];
        this.fluidCellAmounts = new long[fluidCells];
        this.sentFluidCellIds = new int[fluidCells];
        this.sentFluidCellAmounts = new long[fluidCells];
        Arrays.fill(fluidCellIds, -1);
        Arrays.fill(sentFluidCellIds, Integer.MIN_VALUE);
        this.content = new ContentSlot[contentSlots];
        for (int i = 0; i < contentSlots; i++) {
            final int slotKind = slotKindAt(i);
            final int local = pe$manualAssembly() && slotKind == KIND_MANUAL_FLUID ? i - manualSlots()
                : slotKind == KIND_PATTERNS ? i
                : slotKind == KIND_SHARED ? i - PATTERN_PAGE
                    : slotKind == KIND_PER_PATTERN ? i - PATTERN_PAGE - SHARED_SLOTS
                        : slotKind == KIND_ENDOFLAME_CELL ? i - pe$fuelSlots() : i;
            content[i] = new ContentSlot(slotKind, local, inventoryOf(slotKind));
            addSlotToContainer(content[i]);
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(
                    new Slot(player.inventory, 9 + row * 9 + col, invX() + col * CELL, invTop() + row * CELL));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(player.inventory, col, invX() + col * CELL, hotbarTop()));
        }
        // Nothing has been pushed yet: -1 is "differs from every code", so the first detectAndSendChanges pushes the page.
        Arrays.fill(sentCodes, -1);
        applyLayout();
    }

    /**
     * The inventory a content slot falls back to when its port does not exist: every read is empty and every write is
     * dropped, which is exactly what "this window has no such page" has to look like to a {@link Slot}.
     */
    private static final IInventory EMPTY = new IInventory() {
        @Override
        public int getSizeInventory() {
            return 0;
        }

        @Override
        public ItemStack getStackInSlot(int index) {
            return null;
        }

        @Override
        public ItemStack decrStackSize(int index, int count) {
            return null;
        }

        @Override
        public ItemStack getStackInSlotOnClosing(int index) {
            return null;
        }

        @Override
        public void setInventorySlotContents(int index, ItemStack stack) {}

        @Override
        public String getInventoryName() {
            return "pe.empty";
        }

        @Override
        public boolean hasCustomInventoryName() {
            return false;
        }

        @Override
        public int getInventoryStackLimit() {
            // 占位库存也要跟 InfiniStack 的容器上限口径走（它给其它容器答的是 Configurables.maxStackSize）。
            // 答一个大数是安全的：这几格永不持有物品（getSizeInventory() 是 0、写入是空实现、读恒 null），
            // 而 1.7.10 里读它的 Slot#getSlotStackLimit() 之后还要与该叠自己的 getMaxStackSize() 取 min。
            return PeInfiniStackCompat.containerLimit();
        }

        @Override
        public void markDirty() {}

        @Override
        public boolean isUseableByPlayer(EntityPlayer player) {
            return false;
        }

        @Override
        public void openInventory() {}

        @Override
        public void closeInventory() {}

        @Override
        public boolean isItemValidForSlot(int index, ItemStack stack) {
            return false;
        }
    };

    /**
     * The page a family opens on, and the only page it keeps if it has just one. Role 45 is not answered here: its page 0
     * is the fuel port only while that port exists, which a static answer cannot see - see {@link #pe$endoflameKindAt}.
     */
    private static int kindOf(int family) {
        switch (family) {
            case FAMILY_MANUAL:
                return KIND_MANUAL;
            case FAMILY_STOCKING:
                return KIND_STOCKING;
            case FAMILY_MAINTENANCE:
                return KIND_MAINTENANCE;
            case FAMILY_BLOOD_INPUT:
                return KIND_BLOOD_INPUT;
            case FAMILY_BLOOD_PATTERN:
                return KIND_BLOOD_PATTERN;
            case FAMILY_DAISY_FIELD:
                return KIND_DAISY_FIELD;
            case FAMILY_VIOLENT_MOON:
                return KIND_VIOLENT_MOON;
            case FAMILY_MANA_VACUUM:
                return KIND_MANA_VACUUM;
            case FAMILY_CELESTIAL_OVERFLOW:
                return KIND_CELESTIAL_OVERFLOW;
            // 两族各一种格子：炼金仓是一页一个 3x9 幽灵样板区，盖亚的梦魇是十格真物品。两族都没有第二页种类。
            case FAMILY_ALCHEMY_CHAMBERS:
                return KIND_ALCHEMY_PATTERNS;
            case FAMILY_GAIA_NIGHTMARE:
                return KIND_GAIA_NIGHTMARE;
            // 角色 61/62 一族一种格子：五个格（1 真持有 + 4 幽灵）语义在同一 kind 里由端口分。
            case FAMILY_BIOVAT:
                return KIND_BIOVAT_PAGE;
            // 两个神秘时代核心各一种页：一族一种格子，翻页只移动窗口（区），不换种类。
            case FAMILY_ARCANE_CHAMBERS:
                return KIND_ARCANE_PAGE;
            case FAMILY_CRUCIBLE_CHAMBERS:
                return KIND_CRUCIBLE_PAGE;
            // 角色 54 一族一种格子：5 页只移动样板区那 27 格，结构区每页共用。
            case FAMILY_INFUSION_CHAMBERS:
                return KIND_INFUSION_PAGE;
            // 角色 55 一格、角色 56 九格：一族一种格子，页数恒为 1（见 pageCount）。
            case FAMILY_NODE_ANCHOR:
                return KIND_NODE_ANCHOR;
            case FAMILY_HEAVENLY_RESEARCH:
                return KIND_HEAVENLY_RESEARCH;
            // 角色 57/58 两行一种页：十格 / 九格真物品，页签只换格区下面的控件带，不动格子本身。
            case FAMILY_BEE:
                return KIND_BEE_PAGE;
            // 角色 64/65/66 三族各一种格子，页数恒为 1（见 pageCount）。少了这三条它们会落到 KIND_PATTERNS，于是 slotActive 第一句 slotKind != kind 就把整页 121/25 格全判成不活动、applyLayout 全停到窗口外。
            case FAMILY_WIRELESS_SEND_BUS:
                return KIND_WIRELESS_SEND_BUS;
            case FAMILY_MANUAL_FLUID:
                return KIND_MANUAL_FLUID;
            case FAMILY_WIRELESS_SEND_HATCH:
                return KIND_WIRELESS_SEND_HATCH;
            default:
                return KIND_PATTERNS;
        }
    }

    /** How many content slots this window has in front of the player inventory. */
    private int contentCount() {
        switch (family) {
            case FAMILY_MANUAL:
                return manualSlots() + pe$fluidCellTotal();
            case FAMILY_STOCKING:
                return stocking == null ? 0 : Math.min(STOCKING_PAGE, stocking.pe$slotCount());
            case FAMILY_MAINTENANCE:
                return 0;
            case FAMILY_BLOOD_INPUT:
                // 这一组没有分页：64 个格子在构造函数里一次建完，页面只是把它们画在 8x8 的格子上。
                return pe$bloodGroupSlots();
            case FAMILY_BLOOD_PATTERN:
                // 只做样板区：端口自己的共享区/每样板区属于祭坛读取方，不属于这个窗口。
                return PATTERN_PAGE;
            case FAMILY_DAISY_FIELD:
                // 没有分页，也没有样板区/共享区/电路槽：端口那 64 格就是这一页的全部内容。
                return pe$daisySlots();
            case FAMILY_VIOLENT_MOON:
                // 槽表就是一页那么大：一台机器的机器槽 + 它自己的 27 格样板区。翻页改的是这些格子指向的端口槽
                // （absoluteOf），页高不随机台数变化，整份库存（28 * M）也不是一次建完。
                return VIOLENT_MOON_PAGE;
            case FAMILY_ENDOFLAME_PORTS:
                // 两个端口各 64 格，一种是燃料、一种是启命英格子：槽表把两组都建出来，页只点亮其中一组。
                return pe$fuelSlots() + pe$cellSlots();
            case FAMILY_ALCHEMY_CHAMBERS:
                // 槽表就是一页（一个 3x9 区）那么大：页在读数时乘上去（absoluteOf），所以翻页只移动窗口，
                // 天界档的两个区因此各占一整页，页高不随区数变。
                return ALCHEMY_PAGE;
            case FAMILY_GAIA_NIGHTMARE:
                // 十格真物品，没有分页：卡塔纳槽 + 九格输入区就是整份库存（MTEHatchGaiaNightmarePort#PE_SLOT_COUNT）。
                return pe$gaiaSlots();
            case FAMILY_BIOVAT:
                // 两行的格子不一样：红物质 1 格放射材料、天界 4 格幽灵皿（PeBioVatSlots 是唯一真源，端口也照它建库存）。
                return PeBioVatSlots.slotCount(bioVat == null ? null : bioVat.role());
            case FAMILY_ARCANE_CHAMBERS:
                // 槽表就是一页（一个区 = 2 头部槽 + 27 样板槽）那么大：页在读数时乘上去（absoluteOf），翻页只移动窗口，
                // 所以页高不随区数变，整份库存（29 * 区数）也不是一次建完。页大小只问 ChamberPage 一个人。
                return ChamberPage.pageSize(KIND_ARCANE_PAGE);
            case FAMILY_CRUCIBLE_CHAMBERS:
                // 同上，只是头部槽只有一个：28 格一页。
                return ChamberPage.pageSize(KIND_CRUCIBLE_PAGE);
            case FAMILY_INFUSION_CHAMBERS:
                // 槽表就是一页（11 格结构区 + 这个页自己的 27 格样板区 = 38）：页在读数时乘上去（absoluteOf），
                // 结构区每页共用，所以页高不随页数变，整份库存（11 + 135 格）也不是一次建完。
                return INFUSION_PAGE;
            case FAMILY_NODE_ANCHOR:
                // 角色 55 一格：销毁槽。类型列表与开关是控制块，不是内容槽，所以不计在这里。
                return 1;
            case FAMILY_HEAVENLY_RESEARCH:
                // 角色 56 九格：那 3x3 研究笔记队列就是这一页的全部内容（端口自己的 PE_INPUT_SLOTS）。
                return MTEHatchHeavenlyResearchPort.PE_INPUT_SLOTS;
            case FAMILY_BEE:
                // 角色 57 十格（带 D 槽），角色 58 九格（没有 D）：<b>问方块支持哪一行，不问端口</b>——端口还没建出来的
                // 那一刻槽表也得是同一个长度，否则窗口高度会在打开的一瞬间跳一下（{@link #pe$beeRole()}）。
                return pe$beeSlotCount();
            case FAMILY_WIRELESS_SEND_BUS:
                // 角色 64：整份缓存就是一页（11x11=121 格），没有分页。
                return pe$sendBusSlots();
            case FAMILY_MANUAL_FLUID:
            case FAMILY_WIRELESS_SEND_HATCH:
                // 角色 65/66：25 个罐排成 5x5；罐就是这一页的格子（内容见 pe$fluidCell）。
                return pe$fluidCellTotal();
            case FAMILY_MANA_VACUUM:
            case FAMILY_CELESTIAL_OVERFLOW:
                // 这两行没有端口，也就没有格子：窗口是合法的，但是空的（本类每条分支对这两族都答 0/null/无动作）。
                return 0;
            default:
                return CONTENT_SLOTS;
        }
    }

    /** Which page content slot {@code index} of this window belongs to. */
    private int slotKindAt(int index) {
        switch (family) {
            case FAMILY_MANUAL:
                return index < manualSlots() ? KIND_MANUAL : KIND_MANUAL_FLUID;
            case FAMILY_STOCKING:
                return KIND_STOCKING;
            case FAMILY_MAINTENANCE:
                return KIND_MAINTENANCE;
            case FAMILY_BLOOD_INPUT:
                return KIND_BLOOD_INPUT;
            case FAMILY_BLOOD_PATTERN:
                return KIND_BLOOD_PATTERN;
            case FAMILY_DAISY_FIELD:
                return KIND_DAISY_FIELD;
            case FAMILY_VIOLENT_MOON:
                return KIND_VIOLENT_MOON;
            case FAMILY_ENDOFLAME_PORTS:
                // 前 fuelSlots() 格是燃料仓，其余是启命英格子仓：两个端口，两种 kind，页在两者之间切换。
                return index < pe$fuelSlots() ? KIND_ENDOFLAME_FUEL : KIND_ENDOFLAME_CELL;
            case FAMILY_ARCANE_CHAMBERS:
                return KIND_ARCANE_PAGE;
            case FAMILY_CRUCIBLE_CHAMBERS:
                return KIND_CRUCIBLE_PAGE;
            case FAMILY_INFUSION_CHAMBERS:
                return KIND_INFUSION_PAGE;
            case FAMILY_MANA_VACUUM:
                return KIND_MANA_VACUUM;
            case FAMILY_CELESTIAL_OVERFLOW:
                return KIND_CELESTIAL_OVERFLOW;
            case FAMILY_ALCHEMY_CHAMBERS:
                return KIND_ALCHEMY_PATTERNS;
            case FAMILY_GAIA_NIGHTMARE:
                return KIND_GAIA_NIGHTMARE;
            case FAMILY_BIOVAT:
                return KIND_BIOVAT_PAGE;
            // 角色 55 的一格就是本页唯一那一格；角色 56 的九格同一种 kind，靠 local 区分。
            case FAMILY_NODE_ANCHOR:
                return KIND_NODE_ANCHOR;
            case FAMILY_HEAVENLY_RESEARCH:
                return KIND_HEAVENLY_RESEARCH;
            // 角色 57/58 的十格 / 九格同一种 kind，槽号就是 local（两行的槽位表见端口自己的 PE_SLOT_*）。
            case FAMILY_BEE:
                return KIND_BEE_PAGE;
            // 波次 25 的三行：一族一种 kind，槽号就是 local（角色 64 是端口槽号，两个流体族是罐号）。
            case FAMILY_WIRELESS_SEND_BUS:
                return KIND_WIRELESS_SEND_BUS;
            case FAMILY_MANUAL_FLUID:
                return KIND_MANUAL_FLUID;
            case FAMILY_WIRELESS_SEND_HATCH:
                return KIND_WIRELESS_SEND_HATCH;
            default:
                return index < PATTERN_PAGE ? KIND_PATTERNS
                    : index < PATTERN_PAGE + SHARED_SLOTS + SHARED_CIRCUIT_SLOTS ? KIND_SHARED : KIND_PER_PATTERN;
        }
    }

    /** The inventory a page's slot objects read and write: the port of that role, never {@code mInventory}. */
    private IInventory inventoryOf(int pageKind) {
        switch (pageKind) {
            case KIND_MANUAL:
                return manual == null ? EMPTY : manual;
            case KIND_STOCKING:
                return stocking == null ? EMPTY : stocking;
            case KIND_MAINTENANCE:
                return EMPTY;
            case KIND_BLOOD_INPUT:
                return pe$bloodGroupInventory();
            case KIND_BLOOD_PATTERN:
                return bloodPattern == null ? EMPTY : bloodPattern;
            case KIND_DAISY_FIELD:
                return daisy == null ? EMPTY : daisy;
            case KIND_VIOLENT_MOON:
                return violentMoon == null ? EMPTY : violentMoon;
            case KIND_ENDOFLAME_FUEL:
                return fuelPort == null ? EMPTY : fuelPort;
            case KIND_ENDOFLAME_CELL:
                return cellPort == null ? EMPTY : cellPort;
            case KIND_ALCHEMY_PATTERNS:
                return alchemy == null ? EMPTY : alchemy;
            case KIND_GAIA_NIGHTMARE:
                return gaia == null ? EMPTY : gaia;
            case KIND_BIOVAT_PAGE:
                // 五个格全在端口上：0 号是真持有的放射材料，1..4 是幽灵皿的副本，读写在端口里分。
                return bioVat == null ? EMPTY : bioVat;
            case KIND_ARCANE_PAGE:
                return arcane == null ? EMPTY : arcane;
            case KIND_CRUCIBLE_PAGE:
                return crucible == null ? EMPTY : crucible;
            case KIND_INFUSION_PAGE:
                return infusion == null ? EMPTY : infusion;
            case KIND_NODE_ANCHOR:
                return nodeAnchor == null ? EMPTY : nodeAnchor;
            case KIND_HEAVENLY_RESEARCH:
                return heavenly == null ? EMPTY : heavenly;
            case KIND_BEE_PAGE:
                // 两行共用一个 getter：一个方块只带一个蜂巢仓，所以"方块有的那一个"就是本窗口的那一个。
                return bee == null ? EMPTY : bee;
            case KIND_WIRELESS_SEND_BUS:
                // 角色 64 的 121 格就是端口自己的 mInventory：本页是它上面的一个窗口，与角色 2/40/50 同一条。
                return sendBus == null ? EMPTY : sendBus;
            case KIND_MANUAL_FLUID:
            case KIND_WIRELESS_SEND_HATCH:
                // 流体格<b>不</b>读写任何库存：内容是罐（pe$fluidCell），点击在 slotClick 自己那一臂上结算。建在空库存上，
                // 于是原生的每一条读写路径都读不到东西也写不进东西（isItemValid 同时答 false）。
                return EMPTY;
            case KIND_MANA_VACUUM:
            case KIND_CELESTIAL_OVERFLOW:
                return EMPTY;
            default:
                return pattern == null ? EMPTY : pattern;
        }
    }

    /**
     * Which of role 8's parameters this block keeps, i.e. which ones the page may edit. Every tier carries the time
     * multiplier, so that bit is always set; the lock belongs to the celestial block alone
     * ({@link MTEHatchProjectEBase#pe$maintenanceLockSupported()}).
     */
    private int editMask() {
        if (family != FAMILY_MAINTENANCE) return 0;
        int mask = EDIT_PERCENT;
        if (host != null && host.pe$maintenanceLockSupported()) mask |= EDIT_LOCK;
        return mask;
    }

    // ---------------------------------------------------------------- pages

    public int kind() {
        return kind;
    }

    public int page() {
        return page;
    }

    public int patternIndex() {
        return patternIndex;
    }

    /** The pattern a search landed on, or -1; the window prints it next to the search field. */
    public int matchIndex() {
        return matchIndex;
    }

    /** Which family of pages this window shows; fixed when the window was built. */
    public int family() {
        return family;
    }

    /** Content slots of this window, in front of the player inventory. */
    /** Whether this window is the pattern bus's own (its shared catalogue and the extra circuit cell are on it). */
    public boolean pe$sharedCircuitShown() {
        return family == FAMILY_PATTERN && pattern != null;
    }

    /**
     * Whether the shared circuit cell currently holds something the cell no longer accepts. It cannot happen through the
     * window (a non-circuit is refused at the click) and it cannot happen through the bus's faces either
     * ({@code allowPutStack} is false), so a save that has one holds it from a programmatic write. The item is
     * <b>kept</b> - readable, extractable, and still reported as {@code getSharedItems()[0]} - and only the caption
     * changes colour, so nothing the player owns disappears and nothing silently stops being what the machine uses.
     */
    public boolean pe$sharedCircuitFilledWrongly() {
        if (!pe$sharedCircuitShown()) return false;
        final ItemStack there = pattern.getStackInSlot(pattern.pe$circuitSlot());
        return there != null && there.stackSize > 0 && !GTUtility.isAnyIntegratedCircuit(there);
    }

    public int contentSlots() {
        return contentSlots;
    }

    /** Roles 61/62's port when this window is that family, else {@code null}; never creates one. */
    public final PeBioVatPort pe$bioVatPort() {
        return bioVat;
    }

    /** The block's x; read by the page when it sends a ghost dish record ({@code PeNeiGhostDishMessage}). */
    public int x() {
        return x;
    }

    /** The block's y, see {@link #x()}. */
    public int y() {
        return y;
    }

    /** The block's z, see {@link #x()}. */
    public int z() {
        return z;
    }

    /** The row this page serves: 61 on the red matter block, 62 on the pan-galactic one. Never {@code null}. */
    public final HatchRole pe$bioVatRole() {
        return bioVat == null ? HatchRole.HEAVEN_PLAN_PAN : bioVat.role();
    }

    public int patternCount() {
        // 角色 45 的“样板总数”同样是整份库存：两页共 128 格，页头的范围行按 pe$pageSize() 翻（见 pe$pageSize）。
        if (family == FAMILY_ENDOFLAME_PORTS) return contentSlots;
        // 角色 51 的“样板总数”就是它整份库存：页按 PATTERN_PAGE 翻，页头的范围行因此由这一组数算出来
        // （{@code PEGTHatchPatternGui#pe$patternLabel}），不必为它再加一条标题分支。
        if (violentMoon != null) return violentMoon.pe$inventorySize();
        // 角色 47/48 的"样板总数"就是整份区（27 / 54）：页按 ALCHEMY_PAGE 翻，页头范围行因此由这一组数算出来
        // （{@code PEGTHatchPatternGui#pe$patternLabel} 的通用分支），不为它加标题或标签的特例。
        if (alchemy != null) return alchemy.pe$inventorySize();
        // 一个窗口只有一个样板源：FAMILY_PATTERN 读角色 1 的总线，FAMILY_BLOOD_PATTERN 读角色 41 的那一条。
        if (bloodPattern != null) return bloodPattern.pe$patternCount();
        return pattern == null ? 0 : pattern.pe$patternCount();
    }

    /** Role 2's slot count on this block: 121 (the 11x11 grid) or 16 (the 4x4 grid). */
    public int manualSlots() {
        return manual == null ? 0 : manual.pe$slotCount();
    }

    public boolean pe$oreFilterSupported() {
        return stocking != null && stocking.pe$supportsOreFilter();
    }


    /**
     * 那一行绿字：这个倍数按 <b>int32</b> 的基数算出来是多少。它是通用口径（物品那一路的基数就是
     * {@code Integer.MAX_VALUE}），不是当前页面所显示通道的配额——流体页的配额是
     * {@link #pe$stockingCap(boolean)}，两者只在 {@code stockingFluidCap} 也是 {@code Integer.MAX_VALUE} 时才相等。
     */
    public long stockingCapAmount() {
        final long amount = GTHatchConfig.stockingCapAmount(Integer.MAX_VALUE, stockingCapMultiplier());
        return stocking == null ? amount : Math.min(amount,
            stockingGroupCount() == 4 ? 1L << 24 : stockingGroupCount() == 8 ? Integer.MAX_VALUE : amount);
    }

    /**
     * 这一页所显示通道的<b>每槽配额</b>，即端口的 {@code pe$fluidCapLong()} / {@code pe$itemCapLong()}。
     *
     * <p>它才是 {@code pe$previewAmount} 拿去和网络比的那个数，所以"可拉取数量"永远不会超过它：两者之差就是网络
     * 里确实不够的那一段。页面上分开两行显示，因为一个数说不清"这是我的额度"还是"这是网络里有的"。</p>
     */
    public long pe$stockingCap(boolean fluid) {
        if (stocking == null) return 0L;
        return fluid ? stocking.pe$fluidCapLong() : stocking.pe$itemCapLong();
    }

    public int stockingGroupCount() { return stocking == null ? 0 : stocking.pe$groupCount(); }

    public int stockingColumns() { return 4; }

    public int stockingCellSize() { return CELL; }

    public int stockingFluidCount() {
        return Math.max(0, Math.min(STOCKING_PAGE, stockingSlots() - page * STOCKING_PAGE));
    }

    public int stockingFluidX(int local) { return gridX() + local % 4 * CELL; }

    public int stockingFluidY(int local) { return fluidLineTop(local / 4); }

    public int stockingSlotY(int local) { return GRID_TOP + local / 4 * CELL; }

    /** Role 3's slot count per channel on this block: 64 (red matter) or 256 (pan-galactic), of which a page shows {@value #STOCKING_PAGE}. */
    public int stockingSlots() {
        return stocking == null ? 0 : stocking.pe$slotCount();
    }

    /** Whole pages of this window (never 0, so the arrows always have a page to sit on). */
    public int pageCount() {
        switch (family) {
            case FAMILY_STOCKING:
                return Math.max(1, (stockingSlots() + STOCKING_PAGE - 1) / STOCKING_PAGE);
            case FAMILY_PATTERN:
            case FAMILY_BLOOD_PATTERN:
                return Math.max(1, (patternCount() + PATTERN_PAGE - 1) / PATTERN_PAGE);
            case FAMILY_VIOLENT_MOON:
                // 角色 51 一页一台机器：页数就是机台数（暗物质 1 / 红物质 2 / 天界 4），不做除法、不差一——
                // 端口还没到这边时退化成 1，箭头才有一页可站（"页数永远不是 0"是这个方法对所有族的不变式）。
                return Math.max(1, pe$violentMoonMachines());
            case FAMILY_ENDOFLAME_PORTS:
                // 角色 45 的页数就是非空端口的个数，一页一整个仓：不按除法算，否则两个仓不等大时会有两页指向同一种格子。
                return Math.max(1, (pe$fuelSlots() > 0 ? 1 : 0) + (pe$cellSlots() > 0 ? 1 : 0));
            case FAMILY_ALCHEMY_CHAMBERS:
                // 角色 47 只有一页（一个区），角色 48 是两页（两个区各一整页）：页大小同样是 pe$pageSize()。
                return Math.max(1, (pe$alchemySlots() + pe$pageSize() - 1) / pe$pageSize());
            case FAMILY_ARCANE_CHAMBERS:
                // 一区一页：页数就是端口自己记的区数（暗物质 1 / 红物质 3 / 泛银河 5），不做除法、不差一。
                // 端口还没到这边时退化成 1，箭头才有一页可站（"页数永远不是 0"是本方法对所有族的不变式）。
                return Math.max(1, pe$arcaneAreas());
            case FAMILY_CRUCIBLE_CHAMBERS:
                // 同上（暗物质 1 / 红物质 3）。
                return Math.max(1, pe$crucibleAreas());
            case FAMILY_INFUSION_CHAMBERS:
                // 角色 54 的 5 页是 135 格样板区的 5 个窗口：页数就是端口自己的页数（27 格一页），不做除法也不差一。
                return Math.max(1, INFUSION_PAGES);
            case FAMILY_NODE_ANCHOR:
            case FAMILY_HEAVENLY_RESEARCH:
                // 角色 55 一格、角色 56 九格，两族各一页：写出来是为了让“页数恒为 1”在这一族上是一条明确的答案，
                // 而不是 default（九格仍是一页，翻页在这一族上没有下一页可去）。
                return 1;
            case FAMILY_BEE:
                // 角色 57/58：六种操作是<b>页签</b>，不是页——槽表在六个页签上完全一样（见 BEE_SLOT_COLUMNS）。
                return 1;
            case FAMILY_WIRELESS_SEND_BUS:
            case FAMILY_MANUAL_FLUID:
            case FAMILY_WIRELESS_SEND_HATCH:
                // 波次 25 的三行各一页（121 格 / 25 罐 / 25 罐）：不写这一臂答案也是 1（default），写出来是为了让
                // "这三族没有下一页"是一条明说的答案，而不是 default 的副作用。
                return 1;
            default:
                return 1;
        }
    }

    /**
     * <b>How many slots one page of this window shows</b>, i.e. the number the page label walks by
     * ({@code PEGTHatchPatternGui#pe$patternLabel}). {@value #PATTERN_PAGE} for the list families: role 45's page is one
     * whole port, the larger of its two ({@code 1-64/128}, {@code 65-128/128} at 64/64 slots) and roles 47/48's page is
     * one whole 3x9 ghost pattern area
     * ({@code 1-27/27} for the red matter chamber, {@code 1-27/54} and {@code 28-54/54} for the celestial one) - both read
     * through the same generic branch, instead of a special case in the GUI. The two aura cores are answered here as well
     * ({@value #ARCANE_PAGE} and {@value #CRUCIBLE_PAGE}), because their page is one whole <b>area</b> - its header slots
     * and that area's own 27 pattern slots. Role 51 is not answered here: its page is one
     * machine plus that machine's own area, so its label names the machine and walks its range itself
     * ({@code PEGTHatchPatternGui#pe$pageLabel}).
     */
    public int pe$pageSize() {
        // 角色 47/48 的一页是一个完整的 3x9 幽灵样板区（27 格），不是 PATTERN_PAGE：36 不是 27 的整数倍，
        // 按 36 翻页会在把一个区切成两半，页上的 9 列网格就不再是一个区。
        if (family == FAMILY_ALCHEMY_CHAMBERS) return Math.max(1, ALCHEMY_PAGE);
        // 两个神秘时代核心的一页是一个完整的区：2（或 1）个头部槽加上那个区自己的 27 格样板区，29 / 28 格。
        // 不是 PATTERN_PAGE：36 会把一个区的 9 列网格切成两半，而"一页就是一个区"正是这一页的形状。
        if (family == FAMILY_ARCANE_CHAMBERS) return Math.max(1, ChamberPage.pageSize(KIND_ARCANE_PAGE));
        if (family == FAMILY_CRUCIBLE_CHAMBERS) return Math.max(1, ChamberPage.pageSize(KIND_CRUCIBLE_PAGE));
        // 角色 54 的一页是 11 格结构区加上这一页自己的 27 格样板区，38 格：页头只数样板（见 PEGTHatchPatternGui 的
        // pe$infusionLabel），但"一页走多少格"必须按整页答，否则翻页会把样板区数成 27 格以外的范围。
        if (family == FAMILY_INFUSION_CHAMBERS) return Math.max(1, INFUSION_PAGE);
        // 角色 55 一页就是一格：页头走格子数那条路（见 PatternGui 的页标签），页大小也必须答 1，
        // 否则通用范围行会写出这一页根本没有的 1-36/36。
        if (family == FAMILY_NODE_ANCHOR) return 1;
        // 角色 56 一页是那九格笔记队列：同一个理由，页大小答 9 而不是 36。
        if (family == FAMILY_HEAVENLY_RESEARCH) return Math.max(1, MTEHatchHeavenlyResearchPort.PE_INPUT_SLOTS);
        // 角色 45 一页是一个完整的仓：取两个端口里较大的那个，页头的范围行才是真的（64/64 时仍是 1-64/128、65-128/128）。
        return family == FAMILY_ENDOFLAME_PORTS ? Math.max(1, Math.max(pe$fuelSlots(), pe$cellSlots())) : PATTERN_PAGE;
    }

    // ---------------------------------------------------------------- role 8's three parameters

    /** Role 8's time multiplier as the server last told this window; 100 means "the recipe as GregTech computed it". */
    public int maintenancePercent() {
        return maintenancePercent;
    }

    /** Role 8's lock, in ticks, as the server last told this window. */
    public int maintenanceLockTicks() {
        return maintenanceLockTicks;
    }

    /** Whether role 8's lock is on, as the server last told this window. */
    public boolean maintenanceLocked() {
        return maintenanceLock != 0;
    }

    public boolean maintenancePercentEditable() {
        return (maintenanceEdit & EDIT_PERCENT) != 0;
    }

    public boolean maintenanceLockEditable() {
        return (maintenanceEdit & EDIT_LOCK) != 0;
    }

    /** Whether this block carries the lock at all; a block without one draws two rows instead of three. */
    public boolean maintenanceLockSupported() {
        return host != null && host.pe$maintenanceLockSupported();
    }

    // The range and the step are the block's, not the window's: they are constants of its class, so both sides read them
    // from the tile the window was opened on and nothing has to be synced for them.

    /** Lower end of the multiplier on this block; the GUI stops there and the server clamps to it again. */
    public int maintenanceMinPercent() {
        return host == null ? PEMaintenanceDuration.PE_NO_SCALING : host.pe$maintenanceMinPercent();
    }

    /** Upper end of the multiplier on this block; same rule as {@link #maintenanceMinPercent()}. */
    public int maintenanceMaxPercent() {
        return host == null ? PEMaintenanceDuration.PE_NO_SCALING : host.pe$maintenanceMaxPercent();
    }

    /** Step of one click on the multiplier row; a Shift click takes five of them. */
    public int maintenanceStep() {
        return host == null ? 5 : host.pe$maintenanceStep();
    }

    /**
     * Top of one of the parameter rows of the maintenance page; the GUI's buttons sit on it.
     *
     * <p>Below the player inventory, not beside it: one row is {@value #PARAM_LABEL_WIDTH} px of label plus the
     * {@value #PARAM_FIELD_WIDTH} px field the page borrows from role 3's block, which is wider than the strip the grid
     * leaves left of {@link #INV_X} (162 px). Started at {@code GRID_TOP + 16} the field ran from
     * {@code stockParamFieldX()} across the inventory columns and the hotbar - the row band is the whole width here
     * only once the slots are above it.</p>
     */
    public int maintenanceRowTop(int row) {
        return Math.max(pe$itemsBottom(), HOTBAR_TOP + CELL) + PARAM_GAP + row * 24;
    }

    /** The parameter rows this block's page draws: the multiplier, plus the celestial lock switch and its tick count. */
    public int maintenanceRows() {
        return maintenanceLockSupported() ? 3 : 2;
    }

    /** What the window resizes on: the three synced fields in one int. */
    public int layoutKey() {
        return kind << 24 | page << 12 | patternIndex & 0xFFF;
    }

    /**
     * Widest of the two blocks plus both margins. The grid can now be the wider one (11 columns = 198 px against the
     * inventory block's 162), and on the pages where the inventory moved under the grid it is the grid that sets the width.
     */
    public int guiWidth() {
        return Math.max(gridX() + pe$gridColumns() * CELL, invX() + INV_COLUMNS * CELL) + 8;
    }

    /**
     * Where the page label may start: at the inventory's left edge when the inventory stands beside the grid (exactly the
     * {@code invX()} the header used before), and right aligned when it stands under it - there the left edge belongs to the
     * grid, and a label printed on top of the title is worse than one at the far edge of the same header line.
     */
    public int pe$pageLabelX(int labelWidth) {
        return pe$invBelow() ? Math.max(gridX(), guiWidth() - gridX() - labelWidth) : invX();
    }

    /** Height of the current page: the 9x9 shared page is the tall one, the other two only have to clear the inventory. */
    public int guiHeight() {
        return contentBottom() + 28;
    }

    /** One baseline for the whole button bar, so every button shares it whatever the page height is. */
    public int buttonTop() {
        return contentBottom() + 4;
    }

    private int contentBottom() {
        final int bottom = pe$itemsBottom()
            + (pe$fluidBlockReserved() ? FLUID_GAP + FLUID_HEADER + FLUID_LINES * FLUID_LINE : 0)
            + (pe$stockParamsReserved() ? PARAM_GAP + STOCK_PARAM_ROWS * PARAM_ROW : 0)
            // 角色 55 的控制块与角色 56 的源质块：同样只按族保留，窗口高度不随端口到达或角色开关而变。
            + (pe$nodeBlockReserved() ? NODE_GAP + NODE_BLOCK_HEIGHT : 0)
            + (pe$aspectBlockReserved() ? NODE_GAP + ASPECT_ROWS * ASPECT_ROW : 0)
            // 角色 57/58 的页签与控件带：同样只按族保留，窗口高度不随端口到达或当前页签而变。
            + (pe$beeReserved() ? BEE_GAP + BEE_BAND_HEIGHT : 0);
        // The maintenance page draws its rows below the player inventory instead of slots, and the third row of the
        // celestial block reaches past the 9x3 grid the other pages reserve - also the reason the button bar sits below
        // the last row rather than on top of it.
        // 背包挪到格区下方时，页底是背包自己（格区在上面）。背包在右侧时这一行是空操作：格区那条 76px 下界
        // （{@code GRID_TOP + 76}）恰好等于背包的下沿（{@code HOTBAR_TOP + CELL}），所以既有各族的页高一个像素都不变。
        final int withInventory = Math.max(bottom, pe$invBottom());
        return kind == KIND_MAINTENANCE
            ? Math.max(withInventory, maintenanceRowTop(maintenanceRows() - 1) + CELL + 6)
            : withInventory;
    }

    /** Bottom of the slot grid itself; the fluid block of the stocking page hangs below this line. */
    private int pe$itemsBottom() {
        // 角色 54 那一页是 3 行结构区 + 一条缝 + 3 行样板区（见 pe$layoutInfusionPage）：缝不在 rows() 里，
        // 所以页底要单独落到最后一行样板的下沿，否则按钮栏会压在第 6 行的井上。
        if (kind == KIND_INFUSION_PAGE) {
            return GRID_TOP + INFUSION_STRUCTURE_ROWS * CELL + INFUSION_STRUCTURE_GAP
                + (INFUSION_PATTERNS / CHAMBER_COLUMNS) * CELL;
        }
        // 角色 55 只有一行格子，下面接的是控制块（见 contentBottom）：格区自身仍守住 76px 的下界，与角色 49 的一页
        // 同高，按钮栏与玩家背包的位置一处都不动。角色 56 不必单列：它那 3x3 只有 54px，下面那条通用公式同样抬回 76px，
        // 所以它下面的六行源质块仍在原来的位置上。
        if (kind == KIND_NODE_ANCHOR) return GRID_TOP + 76;
        if (pe$manualAssembly()) return GRID_TOP + rows() * CELL + MANUAL_ASSEMBLY_GAP;
        return Math.max(GRID_TOP + rows() * CELL, GRID_TOP + 76);
    }

    private int rows() {
        switch (kind) {
            case KIND_SHARED:
                return 9;
            case KIND_PATTERNS:
            case KIND_STOCKING:
            case KIND_BLOOD_PATTERN:
                return 4;
            case KIND_MANUAL:
                final int side = manualColumns();
                return (contentSlots + side - 1) / side;
            case KIND_BLOOD_INPUT:
                final int bloodSide = bloodInputColumns();
                return bloodSide <= 0 ? 0 : (contentSlots + bloodSide - 1) / bloodSide;
            case KIND_DAISY_FIELD:
                final int daisySide = pe$daisyColumns();
                return daisySide <= 0 ? 0 : (contentSlots + daisySide - 1) / daisySide;
            case KIND_VIOLENT_MOON:
                // 机器槽独占一行，它那 27 格样板区按 9 列排下来是三行：页高恒为 4 行，不随机台数长高。
                // 两区之间的 VIOLENT_MOON_GAP 落在 pe$itemsBottom() 的 76px 下界里：4 行 72px 加那条间隙仍是 74px，
                // 所以页高、按钮栏和玩家背包的位置一处都不用动。
                return 1 + (VIOLENT_MOON_PATTERNS + VIOLENT_MOON_COLUMNS - 1) / VIOLENT_MOON_COLUMNS;
            case KIND_ENDOFLAME_FUEL:
            case KIND_ENDOFLAME_CELL:
                // 一页只画本页那一个端口（64 格 8x8）：页高按它自己那 64 格算，不按槽表里两组之和算。
                final int portSide = columns();
                final int portSlots = kind == KIND_ENDOFLAME_FUEL ? pe$fuelSlots() : pe$cellSlots();
                return portSide <= 0 ? 0 : (portSlots + portSide - 1) / portSide;
            case KIND_ALCHEMY_PATTERNS:
                // 一页就是 27 格 = 9 列 3 行，页高固定，不随区数（3x9 一张样板表）长高。
                return (Math.min(ALCHEMY_PAGE, contentSlots) + 8) / 9;
            case KIND_GAIA_NIGHTMARE:
                // 十格按 9 列排：第一行九格，第二行剩下那一格（0 号是卡塔纳槽）。
                return (contentSlots + 8) / 9;
            case KIND_BIOVAT_PAGE:
                // 五格按 9 列排就是一行：0 号放射材料在最左，四个培养皿格跟在它右边，与端口的下标顺序一致。
                return (contentSlots + 8) / 9;
            case KIND_ARCANE_PAGE:
            case KIND_CRUCIBLE_PAGE:
                // 头部槽（2 个 / 1 个）独占第一行，27 格样板区按 9 列排下来是三行：页高恒为 4 行，不随区数长高，
                // 4 行 72px 加上那条 CHAMBER_HEADER_GAP 仍落在 pe$itemsBottom() 的 76px 下界里。
                return 1 + (CHAMBER_PATTERNS + CHAMBER_COLUMNS - 1) / CHAMBER_COLUMNS;
            case KIND_INFUSION_PAGE:
                // 结构区三行 + 样板区三行：页高恒为 6 行，不随页数长高（那条 INFUSION_STRUCTURE_GAP 由
                // pe$itemsBottom() 自己补上，因为它比 6 行多 4px）。
                return INFUSION_STRUCTURE_ROWS + (INFUSION_PATTERNS + CHAMBER_COLUMNS - 1) / CHAMBER_COLUMNS;
            case KIND_NODE_ANCHOR:
                // 角色 55 一页一格：那一格压在 GRID_TOP 上，所以格区只有一行。
                return 1;
            case KIND_HEAVENLY_RESEARCH:
                // 角色 56 一页九格排成 3x3：三行 54px 仍落在 pe$itemsBottom() 的 76px 下界里，源质块与按钮栏一处不动。
                final int noteSide = pe$noteColumns();
                return noteSide <= 0 ? 0 : (contentSlots + noteSide - 1) / noteSide;
            case KIND_WIRELESS_SEND_BUS:
                // 角色 64：121 格排成 11x11，页高就是 11 行——背包因此挪到格区下方（pe$invBelow）。
                final int sendSide = pe$sendBusColumns();
                return sendSide <= 0 ? 0 : (contentSlots + sendSide - 1) / sendSide;
            case KIND_MANUAL_FLUID:
            case KIND_WIRELESS_SEND_HATCH:
                // 25 罐排成 5x5：页高恒为 5 行（= 90px，仍在 76px 下界之上）。
                return (contentSlots + FLUID_CELL_COLUMNS - 1) / FLUID_CELL_COLUMNS;
            case KIND_MANA_VACUUM:
            case KIND_CELESTIAL_OVERFLOW:
                return 0;
            default:
                return 3;
        }
    }

    private int columns() {
        switch (kind) {
            case KIND_STOCKING:
                return 4;
            case KIND_PER_PATTERN:
                return 3;
            case KIND_MANUAL:
                return manualColumns();
            case KIND_BLOOD_INPUT:
                return bloodInputColumns();
            case KIND_DAISY_FIELD:
                return pe$daisyColumns();
            case KIND_ENDOFLAME_FUEL:
                return pe$squareColumns(pe$fuelSlots());
            case KIND_ENDOFLAME_CELL:
                return pe$squareColumns(pe$cellSlots());
            case KIND_HEAVENLY_RESEARCH:
                // 九格笔记排成 3x3：与角色 40/50 的方阵同一条规则。
                return pe$noteColumns();
            case KIND_BEE_PAGE:
                // 十格与九格都排成 5 列：十格是整齐的两行，九格第二行空一格——两行的槽号因此与端口自己的表逐格对齐。
                return BEE_SLOT_COLUMNS;
            case KIND_WIRELESS_SEND_BUS:
                // 角色 64 的 121 格是方阵：与角色 2 同一条方阵规则（pe$squareColumns），于是也是 11 列。
                return pe$sendBusColumns();
            case KIND_MANUAL_FLUID:
            case KIND_WIRELESS_SEND_HATCH:
                return FLUID_CELL_COLUMNS;
            default:
                return 9;
        }
    }

    /**
     * The columns of role 2's grid: the block's own 4x4 / 6x6 / 8x8, derived from the slot count so a future tier needs
     * no edit here. A count that is not a square falls back to the 9 wide grid every other page uses.
     */
    static final int MANUAL_ASSEMBLY_COLUMNS = 9;
    static final int MANUAL_ASSEMBLY_GAP = 4;

    private int manualColumns() {
        return pe$manualAssembly() ? MANUAL_ASSEMBLY_COLUMNS : pe$squareColumns(manualSlots());
    }

    boolean pe$manualAssembly() {
        return family == FAMILY_MANUAL && manualFluid != null;
    }

    String pe$inputTitle() {
        return pe$familyRole().displayName(host.pe$loreBlock());
    }

    boolean pe$inputCircuitShown() {
        return inputCircuitRole != null;
    }

    int pe$inputCircuit() {
        return inputCircuit;
    }

    private boolean pe$guardedInputView() {
        return family == FAMILY_MANUAL || family == FAMILY_MANUAL_FLUID || family == FAMILY_STOCKING;
    }

    boolean pe$inputViewReady() {
        return !pe$guardedInputView() || inputView != 0;
    }

    int pe$inputView() {
        return inputView;
    }

    boolean pe$matchesInputView(int view) {
        return pe$inputViewReady() && view == inputView;
    }

    private void pe$advanceInputView() {
        do {
            inputView = NEXT_INPUT_VIEW.incrementAndGet();
        } while (inputView == 0);
    }

    private void pe$pushInputView(ICrafting listener) {
        if (!pe$guardedInputView()) return;
        listener.sendProgressBarUpdate(this, BAR_INPUT_VIEW_HIGH, inputView >>> 16);
        listener.sendProgressBarUpdate(this, BAR_INPUT_VIEW_LOW, inputView & 0xFFFF);
    }

    private void pe$syncInputCircuit() {
        if (inputCircuitRole == null || !(player instanceof EntityPlayerMP) || crafters.isEmpty()) return;
        inputCircuit = host.pe$inputCircuit(inputCircuitRole);
        if (inputCircuit == sentInputCircuit) return;
        for (Object crafter : crafters) ((ICrafting) crafter).sendProgressBarUpdate(this, BAR_INPUT_CIRCUIT, inputCircuit);
        sentInputCircuit = inputCircuit;
    }

    private void pe$stepInputCircuit(int step) {
        if (inputCircuitRole == null || kind != kindOf(family) || page != 0 && family != FAMILY_STOCKING
            || step < -1 || step > 1) return;
        final int current = host.pe$inputCircuit(inputCircuitRole);
        final ItemStack held = player.inventory.getItemStack();
        final int sample = GTUtility.isAnyIntegratedCircuit(held) ? held.getItemDamage() : -1;
        final int next = PeHatchInputConfig.nextCircuit(current, step, sample);
        host.pe$setInputCircuit(inputCircuitRole, next);
        pe$syncInputCircuit();
    }

    /**
     * The columns of role 40's grid: its 64 slots are an 8x8 square, so the page uses the same square rule role 2's
     * manual grid uses, and a count that is not a square falls back to the 9 wide grid every other page uses.
     */
    private int bloodInputColumns() {
        return pe$squareColumns(pe$bloodGroupSlots());
    }

    /**
     * How many slots this window's BloodMagic item group has: the red matter altar input ({@link #bloodInput}) or the star
     * crushing offering bus ({@link #starInput}), whichever the block carries. Exactly one of the two is ever non-null, so
     * the four places that need the number and the three that need the inventory ask here instead of repeating the choice.
     */
    private int pe$bloodGroupSlots() {
        if (bloodInput != null) return bloodInput.pe$slotCount();
        return starInput == null ? 0 : starInput.pe$slotCount();
    }

    /** The inventory behind {@link #pe$bloodGroupSlots()}: the same choice, once, for the slot objects. */
    private IInventory pe$bloodGroupInventory() {
        if (bloodInput != null) return bloodInput;
        return starInput == null ? EMPTY : starInput;
    }

    /**
     * How many slots role 50's material group has: the port's own {@code pe$slotCount()} (64 on every tier - see
     * {@code MTEHatchProjectEBase#PE_DAISY_MATERIAL_SLOTS}), or {@code 0} while this side has not materialised the port
     * yet. One family, one port: unlike the BloodMagic pair above there is no second candidate to choose between.
     */
    private int pe$daisySlots() {
        return daisy == null ? 0 : daisy.pe$slotCount();
    }

    /** The columns of that grid: 64 slots are an 8x8 square, so the square rule role 2 and role 40 use applies here too. */
    private int pe$daisyColumns() {
        return pe$squareColumns(pe$daisySlots());
    }

    /**
     * 角色 56 那九格笔记队列的列数：九格是 3x3，所以走的是角色 40/50 同一条方阵规则（{@link #pe$squareColumns}）。
     * 列数与行数都只问这一个方法，页上那颗 3x3 就只会有一个出处。
     */
    private int pe$noteColumns() {
        return pe$squareColumns(MTEHatchHeavenlyResearchPort.PE_INPUT_SLOTS);
    }

    /**
     * How many machines role 51's port of this block has - one page each ({@link #pageCount()}): 1 on the dark matter
     * block, 2 on the red matter one and 4 on the celestial one - or {@code 0} while this side has not materialised the
     * port yet. One family, one port, like {@link #pe$daisySlots()}.
     */
    public int pe$violentMoonMachines() {
        return violentMoon == null ? 0 : violentMoon.pe$machineSlots();
    }

    /**
     * Port slot of the first pattern slot of the page on screen: {@code M + page * 27}, i.e. the port's own
     * {@code pe$patternStart(page)} - content slot {@code s >= 1} of that page addresses this plus {@code s - 1}
     * (see {@link #absoluteOf(int, int)}). Read by the page label, which names that range instead of the whole inventory.
     */
    public int pe$violentMoonPatternStart() {
        return violentMoon == null ? 0 : violentMoon.pe$patternStart(page);
    }

    /** Top of the pattern grid of that page, in window pixels: the machine slot owns the row above it. */
    public int pe$violentMoonPatternTop() {
        return GRID_TOP + CELL + VIOLENT_MOON_GAP;
    }

    /** Right edge of that grid, so the GUI can draw the rule that separates it from the machine slot above. */
    public int pe$violentMoonPatternRight() {
        return GRID_X + VIOLENT_MOON_COLUMNS * CELL;
    }

    /**
     * How many areas {@link HatchRole#AURA_CORE_ARCANE}'s port carries on this block - one page each ({@link #pageCount()}):
     * 1 on the dark matter block, 3 on the red matter one and 5 on the pan-galactic one - or {@code 0} while this side has
     * not materialised the port yet. Read by the page label, which walks {@code Area 2/5 28-54/135}.
     */
    public int pe$arcaneAreas() {
        return arcane == null ? 0 : arcane.pe$areaCount();
    }

    /** The same for {@link HatchRole#AURA_CORE_CRUCIBLE}: 1 / 3 areas, or {@code 0} while the port is not here yet. */
    public int pe$crucibleAreas() {
        return crucible == null ? 0 : crucible.pe$areaCount();
    }

    /** Top of the 3x9 grid under a chamber page's header row, in window pixels - the row the page's rule is drawn on. */
    public int pe$chamberPatternTop() {
        return GRID_TOP + CELL + CHAMBER_HEADER_GAP;
    }

    /** Right edge of that grid, so the GUI can draw the rule that separates it from the header row above it. */
    public int pe$chamberPatternRight() {
        return GRID_X + CHAMBER_COLUMNS * CELL;
    }

    /**
     * Top of the 3x9 pattern grid under an infusion page's structure region, in window pixels - the row the rule between
     * the two regions is drawn on. The structure keeps {@value #INFUSION_STRUCTURE_ROWS} rows of its own above it.
     */
    public int pe$infusionPatternTop() {
        return GRID_TOP + INFUSION_STRUCTURE_ROWS * CELL + INFUSION_STRUCTURE_GAP;
    }

    /** Right edge of that grid, so the GUI can draw the rule that separates the structure region from the patterns. */
    public int pe$infusionPatternRight() {
        return GRID_X + CHAMBER_COLUMNS * CELL;
    }

    /**
     * 角色 54 基座井的计数，<b>服务端最后推来的那一份</b>：页上的 {@code 49/49} 就是这个数。这一侧自己的端口副本
     * 永远是 0（槽里的物品不过线），所以页不读端口，读这里。
     */
    public int pe$infusionPedestals() {
        return infusionPedestals;
    }

    /** The stabiliser well's counter of the same two wells, on the same rule. */
    public int pe$infusionStabilisers() {
        return infusionStabilisers;
    }

    /**
     * How many ghost pattern slots the alchemy port has in total: {@code 27} on the red matter chamber (one area) and
     * {@code 54} on the celestial one (two), or {@code 0} while this side has not materialised the port yet. One family,
     * one port, so unlike the BloodMagic pair there is nothing to choose between.
     */
    private int pe$alchemySlots() {
        return alchemy == null ? 0 : alchemy.pe$inventorySize();
    }

    /** The row of the chamber this window shows (47 or 48); null outside that family. */
    public HatchRole pe$chamberRole() {
        return chamberRole;
    }

    /** Slots of role 49's port: ten (the katar slot and the nine inputs), or {@code 0} while it is not materialised here. */
    private int pe$gaiaSlots() {
        return gaia == null ? 0 : gaia.pe$slotCount();
    }

    /** Slots of role 45's fuel port - the page 0 kind only while it exists - or {@code 0} while it is not materialised. */
    private int pe$fuelSlots() {
        return fuelPort == null ? 0 : fuelPort.pe$slotCount();
    }

    /** Slots of role 45's dandelifeon cell port (page 1), on the rule above - and page 0 while the fuel port is absent. */
    private int pe$cellSlots() {
        return cellPort == null ? 0 : cellPort.pe$slotCount();
    }

    /**
     * Role 45's kind for one page: the fuel port while it exists, the dandelifeon cell port otherwise. A block that has
     * not materialised its fuel port leaves {@link #pe$fuelSlots()} at {@code 0}, so page 0 is the cell page instead of an
     * empty fuel page while 64 cell slots wait on page 1 - which is why {@link #kindOf} cannot answer for this family.
     */
    private int pe$endoflameKindAt(int index) {
        if (pe$fuelSlots() <= 0) return KIND_ENDOFLAME_CELL;
        return index == 0 ? KIND_ENDOFLAME_FUEL : KIND_ENDOFLAME_CELL;
    }

    /**
     * <b>What one role 51 slot takes</b>, mirroring the port's own two gates instead of inventing a third:
     * {@code portSlot} is the <em>port</em> slot behind the content slot ({@link #absoluteOf(int, int)}), so the machine
     * slots ask the tier ({@code MTEHatchViolentMoonPort#pe$isAllowedKind}) exactly as {@code setInventorySlotContents}
     * does before it writes, and a pattern slot asks for an encoded pattern exactly as {@code allowPutStack} does for that
     * region. Nothing is loosened: the port stays the writer, this only stops vanilla's placement and merge paths from
     * asking for a stack the port would silently drop.
     */
    private boolean pe$violentMoonAccepts(int portSlot, ItemStack stack) {
        if (violentMoon == null || portSlot < 0 || stack == null || stack.stackSize <= 0) return false;
        if (violentMoon.pe$isMachineSlot(portSlot)) {
            return violentMoon.pe$isAllowedKind(PeBotaniaRecipes.pe$machineKind(stack));
        }
        return stack.getItem() instanceof ICraftingPatternItem;
    }

    private static int pe$squareColumns(int count) {
        if (count <= 0) return 1;
        final int side = (int) Math.round(Math.sqrt(count));
        return side > 0 && side * side == count ? side : 9;
    }

    // The window's widgets are placed on the same grid the slots are, so the numbers live here and not in the GUI.

    public int gridX() {
        return GRID_X;
    }

    public int gridTop() {
        return GRID_TOP;
    }

    /**
     * This window's content grid columns - the number the layout and the inventory's position both read. Never 0, so a
     * family whose port has not materialised yet still answers a usable grid.
     */
    public int pe$gridColumns() {
        return Math.max(1, columns());
    }

    /**
     * <b>Whether the player inventory stands under the grid instead of beside it.</b> True exactly when the grid is wider
     * than the {@value #INV_COLUMNS} columns the inventory block occupies - the two 11 column pages (role 2's 121 manual
     * slots, role 64's 121 send slots). With the inventory beside an 11 column grid its left edge at {@code 178} sits on
     * top of columns 10 and 11 of the grid (which reach {@code 206}) and all three of its rows sit on the grid's first
     * three: the overlap in the report.
     */
    public boolean pe$invBelow() {
        return pe$gridColumns() > INV_COLUMNS;
    }

    /** Left edge of the player inventory: beside the grid by default, flush with the grid's left edge when it moves under it. */
    public int invX() {
        return pe$invBelow() ? GRID_X : INV_X;
    }

    /** Top of the inventory's first row: under the grid's last row when it moves, at {@link #INV_TOP} otherwise. */
    public int invTop() {
        return pe$invBelow() ? pe$itemsBottom() + INV_BELOW_GAP : INV_TOP;
    }

    /** Top of the hotbar: the same 58 px under the inventory's first row in both layouts (vanilla's own spacing). */
    public int hotbarTop() {
        return invTop() + 58;
    }

    /** Bottom edge of the player inventory block, whatever the layout: the line {@link #contentBottom()} has to clear. */
    public int pe$invBottom() {
        return hotbarTop() + CELL;
    }

    /**
     * The shared circuit cell of role 1's page: the right end of the empty strip directly under the 9x9 grid. Its right edge
     * lines up with the grid's ninth column, its top edge with the grid's bottom edge - the corner the grid leaves free -
     * and it stays clear of {@link #invX()} (170 &lt; 178) and of every catalogue cell above it.
     */
    public int pe$sharedCircuitX() {
        return GRID_X + (SHARED_COLUMNS - 1) * CELL;
    }

    /** One cell below the catalogue's last row - outside the grid flow, so the page keeps its nine rows. */
    public int pe$sharedCircuitY() {
        return GRID_TOP + SHARED_COLUMNS * CELL;
    }

    /**
     * Where the cell's full explanation goes: under the player inventory, in the empty block the tall shared page already
     * pays for (the inventory ends at {@code HOTBAR_TOP + CELL}, the window at {@code contentBottom() + 28}). A caption that
     * has to name the rule does not fit in the strip beside the cell, and truncating it to a single glyph is worse than
     * nothing.
     */
    public int pe$sharedCircuitNoteY() {
        return HOTBAR_TOP + CELL + 6;
    }

    /** Top of the search field: right above the grid, in the header strip. */
    public int searchTop() {
        return GRID_TOP - 22;
    }

    // ---------------------------------------------------------------- the fluid block of the stocking page

    /**
     * Whether this window reserves room for the fluid block below the item grid: the stocking page, with a port behind it.
     *
     * <p>Deliberately independent of the role being switched on, so the window height cannot change under the cursor
     * when the role state arrives late or is switched elsewhere; what that state decides is whether the block is
     * <i>drawn</i> ({@link #pe$fluidAreaShown()}), not how tall the window is.</p>
     */
    public boolean pe$fluidBlockReserved() {
        return family == FAMILY_STOCKING && stocking != null;
    }

    /**
     * Whether the fluid block is drawn: reserved, and the role it belongs to registered and switched on - the same gate
     * the window itself answers to ({@link #canInteractWith}). A page over a switched off role shows no fluid stock.
     */
    public boolean pe$fluidAreaShown() {
        return pe$fluidBlockReserved() && pe$familyRoleOn();
    }

    /** Top of the fluid block: right below the item grid of the stocking page. */
    public int fluidTop() {
        return pe$itemsBottom() + FLUID_GAP;
    }

    /** Top of fluid row {@code index}; {@link #FLUID_LINES} rows fit, the header sits above them. */
    public int fluidLineTop(int index) {
        return fluidTop() + FLUID_HEADER + index * FLUID_LINE;
    }

    /** Bottom of the fluid block, i.e. the line the button bar of this page starts to have room under. */
    public int fluidBottom() {
        return fluidTop() + FLUID_HEADER + FLUID_LINES * FLUID_LINE;
    }

    /**
     * The fluid summary of this window as the server last pushed it. Empty until the first push - the client never reads
     * the port, because on that side there is no buffer to read (see {@link #pe$syncFluids()}).
     */
    public PEGTHatchNetwork.FluidSummary pe$fluidSummary() {
        return fluidSummary;
    }

    /** Client half of {@link #pe$syncFluids()}: the only place the summary moves on a client. */
    public void pe$applyFluidSummary(int summaryPage, PEGTHatchNetwork.FluidSummary summary) {
        if (family != FAMILY_STOCKING || kind != KIND_STOCKING || page != summaryPage) return;
        fluidSummary = summary == null ? PEGTHatchNetwork.FluidSummary.EMPTY : summary;
    }

    // ---------------------------------------------------------------- role 3's groups

    /**
     * The group of one slot <b>of the page on screen</b>, {@code 0..MTEHatchStockingInputPort.PE_GROUPS - 1}; {@code 0} for
     * an index outside the page.
     *
     * <p>Two sources, one answer: on the server the port is asked (it owns the codes), on a client the last push is read
     * ({@link #updateProgressBar}) - the client's port has no codes to ask, and the page still has to draw them. The local
     * index is what the page knows; the port index is that plus the page's offset.</p>
     */
    public int pe$slotCode(int local) {
        if (local < 0 || local >= STOCKING_PAGE) return 0;
        if (player instanceof EntityPlayerMP && stocking != null) {
            return stocking.pe$slotCode(page * STOCKING_PAGE + local);
        }
        return codes[local];
    }

    /** Whether this window draws group digits at all: role 3's page with a port behind it, nothing else. */
    public boolean pe$codesShown() {
        return family == FAMILY_STOCKING && stocking != null;
    }

    // ---------------------------------------------------------------- role 3's three settings

    /** The "x int32" multiplier as the server last stored it: the cap is this times {@code 2,147,483,647}. */
    public long stockingCapMultiplier() {
        return stockMultiplier;
    }

    /** Ticks between two automatic declaration passes, as the server last stored it. */
    public int stockingRefreshTicks() {
        return stockRefresh;
    }

    /** Least amount one slot exposes (items, or mB for the fluid half), as the server last stored it. */
    public int stockingMinPerSlot() {
        return stockMin;
    }

    /** Whether this window has the parameter block at all: role 3's page with a port behind it. */
    public boolean pe$stockParamsReserved() {
        return family == FAMILY_STOCKING && stocking != null;
    }

    /** Top of the parameter block: under the fluid block of the same page. */
    public int stockParamTop() {
        return fluidBottom() + PARAM_GAP;
    }

    /** Top of parameter row {@code row}, i.e. where the GUI puts its text field. */
    public int stockParamRowTop(int row) {
        return stockParamTop() + row * PARAM_ROW;
    }

    /** Left edge of a row's label, and of its field, both on the page's own grid. */
    public int stockParamLabelX() {
        return gridX();
    }

    public int stockParamFieldX() {
        return gridX() + PARAM_LABEL_WIDTH;
    }

    public int stockParamFieldWidth() {
        return PARAM_FIELD_WIDTH;
    }

    public int stockParamFieldHeight() {
        return PARAM_FIELD_HEIGHT;
    }

    /**
     * The three typed settings, applied <b>on the server only</b> - the caller is {@link #pe$applyRequest}, which is reached
     * from a request that has already been resolved from {@code player.openContainer} and re-checked against this block.
     *
     * <p><b>Validation is here, not in the page.</b> The text arrives from a client and is treated as such: it is parsed
     * (anything unparseable keeps the stored value and tells the player), clamped into
     * {@link GTHatchConfig#clampStockingMultiplier} / {@link GTHatchConfig#clampStockingRefresh} /
     * {@link GTHatchConfig#clampStockingMin}, written through the port's own setter - which clamps a second time, so a caller
     * that bypasses this class cannot get around the range either - and then read back, so the field the page shows is the
     * number the block really holds. A rejected or clamped request re-pushes that number
     * ({@link #pe$resyncStock()}), so the page cannot keep displaying an input that was never stored.</p>
     */
    private void pe$applyStockMultiplier(String text) {
        if (!pe$stockingPageLive()) return;
        // A submit answers the last reason, exactly like a role switch answers the panel's.
        pe$setStockStatus(STOCK_STATUS_NONE);
        final Long parsed = pe$parseLong(text);
        if (parsed == null) {
            pe$rejectStock(text);
            pe$resyncStock();
            return;
        }
        final long clamped = GTHatchConfig.clampStockingMultiplier(parsed);
        if (clamped != parsed) {
            pe$clampStock(
                parsed,
                GTHatchConfig.MIN_STOCKING_MULTIPLIER,
                GTHatchConfig.MAX_STOCKING_MULTIPLIER,
                clamped);
        }
        stocking.pe$setCapMultiplier(clamped);
        stockMultiplier = stocking.pe$capMultiplier();
        pe$resyncStock();
    }

    /** The declaration interval of {@link #pe$applyStockMultiplier}: the same parse, clamp, write-back, re-push. */
    private void pe$applyStockRefresh(String text) {
        if (!pe$stockingPageLive()) return;
        pe$setStockStatus(STOCK_STATUS_NONE);
        final Long parsed = pe$parseLong(text);
        if (parsed == null || parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            pe$rejectStock(text);
            pe$resyncStock();
            return;
        }
        final int requested = parsed.intValue();
        final int clamped = GTHatchConfig.clampStockingRefresh(requested);
        if (clamped != requested) {
            pe$clampStock(
                requested,
                GTHatchConfig.MIN_STOCKING_REFRESH,
                GTHatchConfig.MAX_STOCKING_REFRESH,
                clamped);
        }
        stocking.pe$setRefreshTicks(clamped);
        stockRefresh = stocking.pe$refreshTicks();
        pe$resyncStock();
    }

    /** The per-slot minimum of {@link #pe$applyStockMultiplier}: the same parse, clamp, write-back, re-push. */
    private void pe$applyStockMin(String text) {
        if (!pe$stockingPageLive()) return;
        pe$setStockStatus(STOCK_STATUS_NONE);
        final Long parsed = pe$parseLong(text);
        if (parsed == null || parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            pe$rejectStock(text);
            pe$resyncStock();
            return;
        }
        final int requested = parsed.intValue();
        final int clamped = GTHatchConfig.clampStockingMin(requested);
        if (clamped != requested) {
            pe$clampStock(
                requested,
                GTHatchConfig.MIN_STOCKING_MIN_PER_SLOT,
                GTHatchConfig.MAX_STOCKING_MIN_PER_SLOT,
                clamped);
        }
        stocking.pe$setMinPerSlot(clamped);
        stockMin = stocking.pe$minPerSlot();
        pe$resyncStock();
    }

    /** {@code text} as a {@code long}, or {@code null} when it is not one; the page's input is never trusted to be a number. */
    private static Long pe$parseLong(String text) {
        final String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty() || trimmed.length() > 19) return null;
        try {
            return Long.valueOf(trimmed);
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /**
     * {@code text} as an {@code int}, or {@code null} when it is not a number. A value that parses as a {@code long} but
     * does not fit an {@code int} is pinned to the near end of the int range: the setters clamp this tier's range anyway,
     * and narrowing it here would turn a tick count that is too large into a negative one.
     */
    private static Integer pe$parseInt(String text) {
        final Long parsed = pe$parseLong(text);
        if (parsed == null) return null;
        if (parsed < Integer.MIN_VALUE) return Integer.MIN_VALUE;
        if (parsed > Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return parsed.intValue();
    }

    /** Role 3's page only edits while the role is switched on, on this very block, and only with a port behind it. */
    private boolean pe$stockingPageLive() {
        return stocking != null && family == FAMILY_STOCKING && kind == KIND_STOCKING && player instanceof EntityPlayerMP
            && host != null
            && host.pe$isRegistered(HatchRole.DUAL_INPUT_ME)
            && host.pe$roleEnabled(HatchRole.DUAL_INPUT_ME);
    }

    /** One log line for the report, and a status for the page itself: a refused input is shown, never chatted. */
    private void pe$rejectStock(String text) {
        PELogger.logWarn(
            "Stocking page of " + host.getClass()
                .getSimpleName() + ": \"" + text + "\" is not a number, the stored value was kept");
        pe$setStockStatus(STOCK_STATUS_BAD_INPUT);
    }

    /** One log line for the report, so a clamped value is never a silent surprise - and the page is told as well. */
    private void pe$clampStock(long requested, long min, long max, long applied) {
        PELogger.logWarn(
            "Stocking page of " + host.getClass()
                .getSimpleName() + ": " + requested + " is outside " + min + ".." + max + ", so " + applied
                    + " was applied");
        pe$setStockStatus(STOCK_STATUS_CLAMPED);
    }

    /**
     * Records why the page refused or corrected an input. Nothing is said in chat: the window the player is typing in
     * prints it, and the next submit clears it again, so a fumbled keystroke cannot repeat a line anywhere.
     */
    private void pe$setStockStatus(int status) {
        stockStatus = status;
    }

    /**
     * The language key of the last refused or corrected input, or the empty string while there is nothing to say. The
     * two sentences carry no numbers on purpose: the field the player is looking at already shows the value that was
     * kept, and the server cannot translate them - the client's own copy is what gets printed.
     */
    public String pe$stockStatusKey() {
        switch (stockStatus) {
            case STOCK_STATUS_BAD_INPUT:
                return "pe.gt.stocking.gui.input_not_number";
            case STOCK_STATUS_CLAMPED:
                return "pe.gt.stocking.gui.input_clamped";
            default:
                return "";
        }
    }

    /**
     * Forces the next {@link #detectAndSendChanges} to push all three values again: after a rejected or clamped input the
     * stored number may be the one the client already had, and a change-driven push would then never correct the field.
     */
    private void pe$resyncStock() {
        sentStockMultiplier = -1L;
        sentStockRefresh = -1;
        sentStockMin = -1;
        detectAndSendChanges();
    }

    // ---------------------------------------------------------------- the three pages on the port

    /** Whether that content slot is part of the page currently shown. */
    private boolean slotActive(int slotKind, int local) {
        if (slotKind != kind && !(slotKind == KIND_MANUAL_FLUID && pe$manualAssembly())) return false;
        switch (slotKind) {
            case KIND_PATTERNS:
                return page * PATTERN_PAGE + local < patternCount();
            case KIND_SHARED:
                return pattern != null && local < SHARED_SLOTS + SHARED_CIRCUIT_SLOTS;
            case KIND_MANUAL:
                return manual != null && local < manual.pe$slotCount();
            case KIND_STOCKING:
                return stocking != null && page * STOCKING_PAGE + local < stocking.pe$slotCount();
            case KIND_BLOOD_INPUT:
                return local < pe$bloodGroupSlots();
            case KIND_BLOOD_PATTERN:
                return page * PATTERN_PAGE + local < patternCount();
            case KIND_DAISY_FIELD:
                return daisy != null && local < pe$daisySlots();
            case KIND_VIOLENT_MOON:
                // 一页一台机器：本页的 28 格全亮（0 号是机器槽 page，1..27 是它自己的样板区），别的一格不碰。
                // page < M 是防御：端口还没有机器的时候，页上没有任何一格该被点亮。
                return violentMoon != null && local < VIOLENT_MOON_PAGE && page < violentMoon.pe$machineSlots();
            case KIND_ENDOFLAME_FUEL:
                return fuelPort != null && local < pe$fuelSlots();
            case KIND_ENDOFLAME_CELL:
                return cellPort != null && local < pe$cellSlots();
            case KIND_ALCHEMY_PATTERNS:
                // 槽表只有一页大，页是整份区上的一个窗口：本页的第一个区槽 = page * ALCHEMY_PAGE。
                return alchemy != null && page * ALCHEMY_PAGE + local < pe$alchemySlots();
            case KIND_GAIA_NIGHTMARE:
                return gaia != null && local < pe$gaiaSlots();
            case KIND_BIOVAT_PAGE:
                // 端口在就本行的格子全亮：这一族没有分页，格数由行决定（红 1 / 天界 4，见 PeBioVatSlots）。
                return bioVat != null && local < PeBioVatSlots.slotCount(bioVat.role());
            case KIND_ARCANE_PAGE:
                // 一区一页：本页的 29 格全亮（0/1 号是头部槽，2..28 是这个区自己的样板区），别的一格不碰。
                // page < areas 是防御：端口还没有区的时候，页上没有任何一格该被点亮。
                return arcane != null && local < ChamberPage.pageSize(KIND_ARCANE_PAGE) && page < arcane.pe$areaCount();
            case KIND_CRUCIBLE_PAGE:
                // 同上，只是头部槽只有一个：本页 28 格 = 0 号坩埚槽 + 1..27 号样板区。
                return crucible != null && local < ChamberPage.pageSize(KIND_CRUCIBLE_PAGE)
                    && page < crucible.pe$areaCount();
            case KIND_INFUSION_PAGE:
                // 一页 38 格全亮：0..10 是结构区（每页相同、共用），11..37 是这一页自己的 27 格样板区。
                return infusion != null && local >= 0 && local < INFUSION_PAGE;
            case KIND_NODE_ANCHOR:
                // 角色 55 只有 0 号格；端口不在时一格都不亮（与角色 49 的门同一条）。
                return nodeAnchor != null && local == 0;
            case KIND_HEAVENLY_RESEARCH:
                // 角色 56 这一页就是那九格笔记队列：0..8 号格全亮，端口不在时一格都不亮。
                return heavenly != null && local >= 0 && local < MTEHatchHeavenlyResearchPort.PE_INPUT_SLOTS;
            case KIND_BEE_PAGE:
                // 角色 57/58 这一页就是那十格 / 九格真物品，照角色 56 那一条写：端口不在时一格都不亮，格数问
                // pe$beeSlotCount()（与 contentCount() 同一个来源，不是另写一个 10）。<b>少了这一臂整页就是死的</b>：
                // 每一格都落到下面 default 那一臂去问 patternIndex 与 patternCount()，而蜂巢这一族没有样板、那个下标
                // 也不是 0..count 里的数，答案恒为 false，applyLayout 于是把十格全停到窗口外——放不进、取不出、
                // 点不动，isItemValid 与 getStack 又在第一句就问这一臂，于是每个读格动作都答空。
                return bee != null && local >= 0 && local < pe$beeSlotCount();
            case KIND_WIRELESS_SEND_BUS:
                // 角色 64 一页就是整份缓存：端口在就 0..count-1 全亮。
                return sendBus != null && local >= 0 && local < pe$sendBusSlots();
            case KIND_MANUAL_FLUID:
            case KIND_WIRELESS_SEND_HATCH:
                // 流体格：罐在（端口在）就全亮，一格不少——空罐也要能点、要能画成井。
                return local >= 0 && local < pe$fluidCellTotal();
            case KIND_MANA_VACUUM:
            case KIND_CELESTIAL_OVERFLOW:
                return false;
            default:
                return patternIndex >= 0 && patternIndex < patternCount() && local < PER_PATTERN_SLOTS;
        }
    }

    /** The port slot a content slot addresses right now, or -1 while it is parked. */
    private int absoluteOf(int slotKind, int local) {
        if (!slotActive(slotKind, local)) return -1;
        switch (slotKind) {
            case KIND_PATTERNS:
                return page * PATTERN_PAGE + local;
            case KIND_SHARED:
                // The 81 catalogue slots keep their mapping exactly; the one extra local addresses the block's shared
                // circuit slot, which sits right behind the patterns (patternCount) and is what getSharedItems() reports
                // first.
                return local < SHARED_SLOTS ? pattern.pe$sharedStart() + local : pattern.pe$circuitSlot();
            case KIND_MANUAL:
                // Role 2's region is the whole inventory of its port: index 0 is slot 0.
                return local;
            case KIND_STOCKING:
                // Role 3's item region has the same numbering: the page is a window over it.
                return page * STOCKING_PAGE + local;
            case KIND_BLOOD_INPUT:
                // 角色 40 的区域就是整个库存：0 号格就是 0 号槽。
                return local;
            case KIND_BLOOD_PATTERN:
                // 角色 41 的样板区从 0 开始（pe$patternStart()），页只是这块区域上的一个窗口。
                return page * PATTERN_PAGE + local;
            case KIND_DAISY_FIELD:
                // 角色 50 的区域同样就是整个库存：0 号格就是 0 号槽（pe$regionStart() 恒为 0）。
                return local;
            case KIND_VIOLENT_MOON:
                // 页 p 上 0 号格 = 机器槽 p（端口 pe$machineSlot(p) == p）；s >= 1 号格 = 这台机器样板区的第 s-1 格，
                // 而样板区的首槽是 M + p*27（端口自己的 pe$patternStart(p)）。所以整条公式是
                //   s == 0 -> p
                //   s >= 1 -> M + p * 27 + (s - 1)
                return local == 0 ? page : violentMoon.pe$patternStart(page) + local - 1;
            case KIND_ENDOFLAME_FUEL:
            case KIND_ENDOFLAME_CELL:
                // 角色 45 一页就是一个端口：0 号格就是那个仓的 0 号槽（页面本身已经分开了两个端口）。
                return local;
            case KIND_ALCHEMY_PATTERNS:
                // 角色 47/48 的区域从 0 开始（区 a 的首槽 = a * 27），页只是这块区域上的一个窗口。
                return page * ALCHEMY_PAGE + local;
            case KIND_GAIA_NIGHTMARE:
                // 角色 49 的区域就是整个库存：0 号格就是卡塔纳槽（PE_KATAR_SLOT），1..9 是输入区。
                return local;
            case KIND_BIOVAT_PAGE:
                // 角色 61/62 的区域就是整个库存：local 0 是放射材料格、1..4 是四个幽灵皿格，与端口的绝对下标同号。
                return local;
            case KIND_ARCANE_PAGE:
                // 区 p 上 0 号格 = 工作台槽 2p，1 号格 = 动力槽 2p+1（端口自己的 pe$workbenchSlotOf/pe$wandSlotOf），
                // s >= 2 号格 = 这个区样板区的第 s-2 格，而样板区首槽是 2*areas + 27*p（端口自己的 pe$patternStart(p)）：
                //   s == 0 -> 2p
                //   s == 1 -> 2p + 1
                //   s >= 2 -> 2*areas + 27*p + (s - 2)
                // 就是上面那三条式子的一个实现（ChamberPage.absolute），不是另写一份：头部 2p / 2p+1，样板 2*areas + 27p。
                return ChamberPage.absolute(KIND_ARCANE_PAGE, page, local, arcane.pe$areaCount());
            case KIND_CRUCIBLE_PAGE:
                // 区 p 上 0 号格 = 坩埚槽 p（端口自己的 pe$crucibleSlotOf(p)），s >= 1 号格 = 样板区第 s-1 格，
                // 而样板区首槽是 areas + 27*p（pe$patternStart(p)）：
                //   s == 0 -> p
                //   s >= 1 -> areas + 27*p + (s - 1)
                // 同上，只是头部只有一个：头部 p，样板 areas + 27p。
                return ChamberPage.absolute(KIND_CRUCIBLE_PAGE, page, local, crucible.pe$areaCount());
            case KIND_INFUSION_PAGE:
                // 结构区 11 格每页相同、共用，所以局内号就是端口槽号（0 矩阵、1..4 石、5..8 砖、9 基座、10 稳定物）；
                // 样板区首槽是 11 + 27 * page（端口自己的 PE_PATTERN_START）：
                //   local <  11 -> local
                //   local >= 11 -> 11 + 27 * page + (local - 11)
                // 就是上面那两条式子的一个实现（InfusionPage.absolute），不是另写一份。
                return InfusionPage.absolute(page, local);
            case KIND_NODE_ANCHOR:
                // 角色 55 的区域就是整个库存：0 号格就是 0 号槽（恒等，与角色 40/50 同一条）。
                return local;
            case KIND_HEAVENLY_RESEARCH:
                // 角色 56 的九格队列从 0 号槽起（端口自己的 PE_INPUT_SLOT）：本页第 s 格就是 s 号槽，同样恒等。
                return local;
            case KIND_BEE_PAGE:
                // 角色 57/58 的区域就是整个库存：0 号格就是 0 号槽（与角色 40/50 同一条恒等），一行 10 格一行 9 格都是。
                return local;
            case KIND_WIRELESS_SEND_BUS:
                // 角色 64 的区域就是整个缓存：0 号格就是 0 号槽（与角色 2/40/50 同一条恒等）。
                return local;
            case KIND_MANUAL_FLUID:
            case KIND_WIRELESS_SEND_HATCH:
                // 流体格没有"端口槽"：格号就是罐号，读写走 pe$tankAt/pe$setTankAt，这里只把格号原样交出去。
                return local;
                default:
                return pattern.pe$perPatternStart(patternIndex) + local;
        }
    }

    /**
     * Positions every content slot for the current page and parks the rest; both sides run this, positions are local.
     *
     * <p><b>Role 51 draws in two regions</b> ({@link #VIOLENT_MOON_GAP}): content slot 0 - the machine - sits alone on the
     * top row, and its 27 pattern slots start one row down, so the two halves of the page never touch. Every other family
     * draws one grid, in the order its content slots are numbered.</p>
     */
    private void applyLayout() {
        for (int i = 0; i < contentSlots; i++) {
            final ContentSlot slot = content[i];
            if (slotActive(slot.kind, slot.local)) {
                // 两族的一页都是"头部行 + 3x9 样板区"两块（见 pe$layoutChamberPage）；这里先答，下面两条既有分支
                // 一个字节不动。
                if (slot.kind == KIND_ARCANE_PAGE || slot.kind == KIND_CRUCIBLE_PAGE) {
                    pe$layoutChamberPage(slot);
                    continue;
                }
                // 角色 54 那一页是三块：结构区三行（矩阵 + 两个吸收槽 / 四块石 / 四块砖）、一条缝、样板区三行。
                if (slot.kind == KIND_INFUSION_PAGE) {
                    pe$layoutInfusionPage(slot);
                    continue;
                }
                // 角色 55 一页一格：那一格压在格区左上角（与角色 49 的两行同一条起点），居中反而会与页头的
                // 状态行和标题抢位置。角色 56 不在这里：它那九格走下面的通用网格，columns() 答 3，于是排成 3x3。
                if (slot.kind == KIND_NODE_ANCHOR) {
                    slot.xDisplayPosition = GRID_X;
                    slot.yDisplayPosition = GRID_TOP;
                    continue;
                }
                // 角色 1 共享页上的共享电路格：压在 9x9 网格<b>正下方那条空带的最右端</b>，也就是"9x9 那一栏的右下角"——
                // 网格右侧只剩 INV_X 之前 8 px 的缝，放不下任何格子；网格下方这条带子是空的，而它的右端垂直对齐第 9 列，
                // 读起来就是 9x9 的右下。进网格流会变成第 10 行并把页高顶出去，所以它单独定位。
                if (slot.kind == KIND_SHARED && slot.local == SHARED_SLOTS) {
                    slot.xDisplayPosition = pe$sharedCircuitX();
                    slot.yDisplayPosition = pe$sharedCircuitY();
                    continue;
                }
                if (slot.kind == KIND_VIOLENT_MOON) {
                    // 0 号格是这一台的机器槽，独占第一行；1..27 是它的样板区，从机器槽下面那一行起按 9 列排（3 行）。
                    final int patterns = slot.local - 1;
                    final boolean machine = slot.local == 0;
                    slot.xDisplayPosition = GRID_X + (machine ? 0 : patterns % VIOLENT_MOON_COLUMNS * CELL);
                    slot.yDisplayPosition = machine ? GRID_TOP
                        : GRID_TOP + CELL + VIOLENT_MOON_GAP + patterns / VIOLENT_MOON_COLUMNS * CELL;
                } else {
                    slot.xDisplayPosition = GRID_X + slot.local % columns() * CELL;
                    slot.yDisplayPosition = GRID_TOP + slot.local / columns() * CELL;
                    if (pe$manualAssembly() && slot.kind == KIND_MANUAL_FLUID) {
                        slot.yDisplayPosition = GRID_TOP + PeStockingDropTarget.tankOffset(slot.local, manualSlots(), CELL,
                            MANUAL_ASSEMBLY_COLUMNS, MANUAL_ASSEMBLY_GAP);
                    }
                }
            } else {
                slot.xDisplayPosition = OFFSCREEN;
                slot.yDisplayPosition = OFFSCREEN;
            }
        }
    }

    /**
     * Positions one content slot of a chamber page: the {@value #ARCANE_HEADERS} / {@value #CRUCIBLE_HEADERS} header slots
     * on the first row, and that area's {@value #CHAMBER_PATTERNS} pattern slots on the three rows under them - the shape
     * role 51's page has ({@link #VIOLENT_MOON_GAP}), with a header row wide enough for two wells instead of one.
     */
    private void pe$layoutChamberPage(ContentSlot slot) {
        // 坐标只由 ChamberPage 一个人算：头部格走网格自己的第 0/1 列、压在 GRID_TOP 上，与样板格同一个 18px 足迹。
        slot.xDisplayPosition = ChamberPage.x(slot.kind, slot.local);
        slot.yDisplayPosition = ChamberPage.y(slot.kind, slot.local);
    }

    /**
     * Positions one content slot of an infusion page: the eleven structure slots on three rows of their own
     * (<b>3 + 4 + 4</b>, deliberately not a 9 column grid), the {@value #INFUSION_STRUCTURE_GAP} px gap under them, then
     * this page's 27 patterns on the three rows under that.
     *
     * <p>The coordinates are {@link InfusionPage}'s alone, so the layout, the page label and the absolute slot behind a
     * position cannot disagree - the failure this separation exists to prevent is a matrix well drawn as the first
     * pattern of the page.</p>
     */
    private void pe$layoutInfusionPage(ContentSlot slot) {
        slot.xDisplayPosition = InfusionPage.x(slot.local);
        slot.yDisplayPosition = InfusionPage.y(slot.local);
    }

    // ---------------------------------------------------------------- roles 55 and 56

    /**
     * 这个方块所在的世界，或 null。端口那几个读节点的方法（{@code pe$nodeType}、{@code pe$nodeStateText}）要它，
     * 而容器只有坐标与方块本身。
     */
    private World pe$hostWorld() {
        final IGregTechTileEntity base = host == null ? null : host.getBaseMetaTileEntity();
        return base == null ? null : base.getWorld();
    }

    /** 端口报的类型名在 {@code PeNodeAnchorCore#PE_TYPES} 里的下标；读不到（没绑定/区块没加载）答 -1。 */
    private static int pe$typeIndexOf(String type) {
        if (type == null) return -1;
        for (int i = 0; i < PeNodeAnchorCore.PE_TYPES.length; i++) {
            if (PeNodeAnchorCore.PE_TYPES[i].equals(type)) return i;
        }
        return -1;
    }

    /** 服务端：端口那五个位合成一位集；端口不在时答 0（客户端不调用，它只读进度条送来的副本）。 */
    private int pe$nodeBitsOf() {
        if (nodeAnchor == null) return 0;
        int bits = 0;
        if (nodeAnchor.pe$refined()) bits |= NODE_BIT_REFINED;
        if (nodeAnchor.pe$charged()) bits |= NODE_BIT_CHARGED;
        if (nodeAnchor.pe$stabilised()) bits |= NODE_BIT_STABILISED;
        if (nodeAnchor.pe$stabilisedAdvanced()) bits |= NODE_BIT_ADVANCED;
        if (nodeAnchor.pe$viewRadius() != PeNodeAnchorCore.PE_RADIUS_NATIVE) bits |= NODE_BIT_RADIUS;
        if (nodeAnchor.pe$energized()) bits |= NODE_BIT_ENERGIZED;
        return bits;
    }

    /**
     * 服务端：把两个端口此刻的事实读进这一页要推给客户端的四个字段。一次点击之后马上读一遍，页面因此不必等到
     * 下一拍才跟上自己刚做的改动；{@link #detectAndSendChanges} 每拍也读一遍，所以别处（方块自己的 tick）改动的
     * 状态同样会到页面上。
     */
    private void pe$refreshNodeView() {
        if (nodeAnchor != null) {
            nodeTypeView = pe$typeIndexOf(nodeAnchor.pe$nodeType(pe$hostWorld()));
            nodeBits = pe$nodeBitsOf();
            nodeRadius = nodeAnchor.pe$viewRadius();
        }
        if (heavenly != null) {
            for (int i = 0; i < nodeAspects.length; i++) {
                nodeAspects[i] = heavenly.pe$nodeAmount(i);
            }
        }
    }

    /** 角色 55 那一页在不在：本族，且端口已经建出来。 */
    public boolean pe$nodeAnchorPage() {
        return family == FAMILY_NODE_ANCHOR && nodeAnchor != null;
    }

    /** 角色 56 那一页在不在：本族，且端口已经建出来。 */
    public boolean pe$researchPage() {
        return family == FAMILY_HEAVENLY_RESEARCH && heavenly != null;
    }

    // ---------------------------------------------------------------- roles 57 and 58: the two bee nests

    /**
     * 角色 57/58 那一页在不在：<b>只看族</b>，与角色 55 的控制块、角色 3 的流体块同一条规则——格区下面的页签与控件带
     * 按族保留，所以窗口高度不随端口建没建出来而变（{@link #contentBottom()}）。
     */
    public boolean pe$beeReserved() {
        return family == FAMILY_BEE;
    }

    /**
     * 这一扇窗属于哪一条蜂巢行：{@link HatchRole#BEE_EDEN_RED}（十格，带 D 槽）还是 {@link HatchRole#BEE_PARADISE_PAN}
     * （九格）。
     *
     * <p><b>问支持位，不问端口。</b>理由与 {@code PEGTHatchGuiHandler#pe$starRow} 同一条：客户端这一侧的端口可能还没随
     * 描述包建出来，而槽数、按钮带与窗口高度在这一刻就得有答案。两条都不支持的方块（只有手搓的请求会走到那里）答
     * {@code null}，调用方退回红物质那一行。</p>
     */
    public HatchRole pe$beeRole() {
        if (family != FAMILY_BEE || host == null) return null;
        if (host.pe$supportsRole(HatchRole.BEE_EDEN_RED)) return HatchRole.BEE_EDEN_RED;
        return host.pe$supportsRole(HatchRole.BEE_PARADISE_PAN) ? HatchRole.BEE_PARADISE_PAN : null;
    }

    /**
     * 这一行真正的格数（十 / 九），<b>{@link #contentCount} 与 {@link #slotActive} 的同一个来源</b>。
     *
     * <p>两处各算一遍的那个版本已经出过事：槽表按十格建好，判活的那一臂却落回样板那一族，问的是样板数与
     * {@code patternIndex}——蜂巢这一族两样都没有，于是每一格都被停到窗口外（{@code OFFSCREEN}），放不进、取不出、
     * 点不动，每个读格动作都答 {@code EMPTY_SLOT}，连 {@code isItemValid} 都在第一个判断里答 false。</p>
     *
     * <p>长度只问方块支持哪一行（{@link #pe$beeRole()}），不问端口：客户端这一侧端口可能还没随描述包建出来，而在那一刻
     * 槽表长度就必须有答案。</p>
     */
    private int pe$beeSlotCount() {
        return pe$beeRole() == HatchRole.BEE_PARADISE_PAN ? MTEHatchParadisePort.PE_SLOT_COUNT
            : MTEHatchEdenPort.PE_SLOT_COUNT;
    }

    /**
     * 蜂巢页上一格自己贴的那几个字（{@code 1} / {@code 2} / {@code 3A}…{@code 3D} / {@code 4A} / {@code 4B} / {@code 6}），
     * 这一格不写字时答 {@code null}。
     *
     * <p>十格与九格在这一页长得一模一样，玩家对不上"哪一格是第几栏"，而一格没有 tooltip 能说明自己，所以字只能贴在格子
     * 上。字全部从端口答：D 槽走 {@code pe$dSlot()}（天界那一行答 -1，于是没有 3D），4 号栏与 6 号栏各两格走
     * {@code pe$dupeSlot*} / {@code pe$sixSlot*}——与 {@link #slotActive} 判活时问的是同一批答案，端口换了布局这些字跟着
     * 走。1 号 / 2 号栏固定在 0、1 两格，3 号栏 A/B/C 从 A 紧排到 C 槽（{@link #BEE_SLOT_OUTPUT}），于是这里只剩"往后数"
     * 这一条规则，槽位表不必抄第三遍。</p>
     *
     * <p>端口不在时一格都不写（客户端这一侧它可能还没随描述包建出来）：不知道就别写。任何一个下标越出本页槽数或越出端口
     * 库存时，那一格同样答 {@code null}——猜一个号码比空着更难查。</p>
     */
    public String pe$beeSlotTag(int local) {
        if (bee == null || local < 0 || local >= pe$beeSlotCount()) return null;
        if (beeTags == null) beeTags = pe$beeTags();
        return local < beeTags.length ? beeTags[local] : null;
    }

    /** {@link #pe$beeSlotTag} 的后备表，按下标一次建好；两个操作落到同一个槽上时那一格留空，不替端口挑一个。 */
    private String[] pe$beeTags() {
        final String[] tags = new String[Math.max(0, Math.min(pe$beeSlotCount(), bee.pe$slotCount()))];
        final int[] slots = { 0, 1, BEE_SLOT_OUTPUT - 2, BEE_SLOT_OUTPUT - 1, BEE_SLOT_OUTPUT, bee.pe$dSlot(),
            bee.pe$dupeSlotA(), bee.pe$dupeSlotB(), bee.pe$sixSlotA(), bee.pe$sixSlotB() };
        final String[] labels = { "1", "2", "3A", "3B", "3C", "3D", "4A", "4B", "6", "6" };
        for (int i = 0; i < slots.length; i++) {
            final int slot = slots[i];
            if (slot < 0 || slot >= tags.length || tags[slot] != null) continue;
            tags[slot] = labels[i];
        }
        return tags;
    }

    /**
     * 当前页签会用到哪几格，从 {@link #pe$beeSlotTag} 那张标签表<b>反推</b>：标签首字符等于“页签序号 + 1”的那几格就属于
     * 这一页，按标签表的下标顺序用空格连起来。
     *
     * <p><b>为什么不是另写一句文案。</b>格子上贴的字本来就是玩家对槽位的称呼（{@code 1} / {@code 2} /
     * {@code 3A}…），再手写一份“本页用 1、2 号栏”的说明，两处就会分家：端口换了布局、天界仓没有 D 槽，文案不会跟着变，
     * 格子上的字会。所以这里只做一次字符比较，标签表怎么变，提示就怎么变。</p>
     *
     * <p><b>空串与 {@code null} 是两件事。</b>第 5 个页签（0 起算的 4）一个槽都不用，反推出来是<b>空串</b>——页上要的正是
     * “本页不用槽位”这句话。答 {@code null} 只表示<b>问不出来</b>：这一页不是蜂巢那一族，或者端口还没随描述包建出来。
     * 两者混成一个值，页就无法区分“不用”和“还不知道”。</p>
     *
     * <p><b>同一个标签只留第一次出现的那一个。</b>6 号栏两格都标 {@code 6}（天界仓只要一只蜂、任一格皆可，D15），照直连
     * 起来读成 {@code 6 6}：格子上已经各贴了一个 6，提示里再写一遍像个编号写错了，而多出来的那个字除了“两格一样”也说不出别
     * 的——那件事格子上写着。去重按第一次出现的顺序，{@code 3A 3B 3C 3D} 这种互不相同的照旧全列；九格与十格的区别同样自动
     * 跟着走（天界仓 {@code pe$dSlot()} 答 -1，没有 3D）。</p>
     */
    public String pe$beeSlotHint() {
        if (family != FAMILY_BEE || bee == null) return null;
        if (beeTags == null) beeTags = pe$beeTags();
        final char lead = (char) ('1' + pe$beeTab());
        final Set<String> written = new HashSet<>();
        final StringBuilder text = new StringBuilder();
        for (String tag : beeTags) {
            if (tag == null || tag.isEmpty() || tag.charAt(0) != lead) continue;
            if (!written.add(tag)) continue;
            if (text.length() > 0) text.append(' ');
            text.append(tag);
        }
        return text.toString();
    }

    /** 这一页是不是天界那一行（角色 58）：决定第三个按钮写「安乐」还是「灭绝」，以及页上有没有那道十秒闸门。 */
    public boolean pe$beeCelestial() {
        return pe$beeRole() == HatchRole.BEE_PARADISE_PAN;
    }

    /**
     * 页上的按钮画不画成可按：<b>只看端口在不在</b>，与角色 55 那一族同一条（{@code pe$nodeAnchorPage}）。
     *
     * <p>开关与注册位<b>不</b>参与这条判断：客户端的那两位要等方块的描述包，晚一拍就会让整条控件带变成一片灰、看起来
     * 像坏了。真正的权威在服务端（{@link #pe$beePageLive()} 与被它守着的 {@link #pe$applyBee}），一次被拒绝的按下会
     * 由状态行说明原因。</p>
     */
    public boolean pe$beeLive() {
        return family == FAMILY_BEE && bee != null;
    }

    /** 当前操作页签，0..5；服务端推来的那一份。 */
    public int pe$beeTab() {
        return beeView.tab();
    }

    /**
     * 十三行里第 {@code row} 行的选择态：12 个性状行各六态（0..5），物种行七态（0..6，多出的一态是杂交，见 D11 与
     * {@code MTEHatchBeePort#pe$stateCount}）。这里只转述网络快照里的值，不钳位——钳位是端口的责任。
     */
    public int pe$beeSelection(int row) {
        return beeView.selection(row);
    }

    /** 十二个等位基因选择器的第 {@code row} 行的下标，{@code -1} = 还没选。 */
    public int pe$beeAllele(int row) {
        return beeView.allele(row);
    }

    /** 蜂型选择：0 雄蜂 / 1 公主蜂（{@code PeBeeLink#PE_TYPE_DRONE} / {@code PE_TYPE_PRINCESS}）。 */
    public int pe$beeType() {
        return beeView.type();
    }

    /**
     * D14 的候选列表：这一对父本在突变表里的全部结果（天界那一行），红物质那一行恒为空——它不选，是自己在可行候选里随机取。
     *
     * <p>页上只在候选数 ≥2 时画出那个选择器，所以长度就是可见性条件本身。下标与列表是同一份快照里的两个字段：端口那一侧读
     * 列表时已经把下标钳进列表（候选缩小时），页上不必再算一次。</p>
     */
    public String[] pe$beeCrossResults() {
        return beeView.crossResults();
    }

    /** 玩家选中的那一个候选在 {@link #pe$beeCrossResults()} 里的下标。 */
    public int pe$beeCrossIndex() {
        return beeView.crossIndex();
    }

    /** 红物质那一行那道全局闸门还剩多少 tick；天界那一行恒为 0（D4）。 */
    public int pe$beeCooldown() {
        return beeView.cooldown();
    }

    /** 端口最后一次回答的状态码（0..22）；页上按 {@link #pe$beeStatusKey()} 翻译成一句话。 */
    public int pe$beeStatus() {
        return beeView.status();
    }

    /** 种群第 {@code row} 行的品种 uid，{@code null} = 这一行空着。 */
    public String pe$beeSpeciesUid(int row) {
        return beeView.speciesUid(row);
    }

    /** 第 {@code row} 行雄蜂繁殖度；天界那一行的两列同值（{@code MTEHatchBeePort#pe$speciesRates}）。 */
    public long pe$beeMale(int row) {
        return beeView.rate(row, 0);
    }

    /** 第 {@code row} 行雌蜂繁殖度。 */
    public long pe$beeFemale(int row) {
        return beeView.rate(row, 1);
    }

    /** 第 {@code row} 行是不是冻结着（A6）。 */
    public boolean pe$beeFrozen(int row) {
        return beeView.frozen(row);
    }

    /** 端口的 {@code PE_BEE_STATUS_*} 一共二十三条：键与英文回退句都按这个上界算，越界的码按最后一条印。 */
    public static final int BEE_STATUS_COUNT = 23;

    /**
     * 当前状态的语言键，下标就是端口的 {@code PE_BEE_STATUS_*}——<b>每一条都有自己的键</b>，于是任何一次拒绝都能在页上
     * 自己解释清楚，而不是让玩家对着一个不动的按钮猜。
     *
     * <p>键按下标拼（{@code pe.gt.hatch.gui.bee_status_<n>}）而不是按二十三个常量名，因为这一族有<b>两个</b>绘制方：页
     * （{@link PEGTHatchPatternGui}）与角色面板的窗格（{@code PEGTHatchClient.Screen}），而后者没有容器可问。派生规则
     * 写在这里一次，两处都调它，就不会出现"页上有句子、窗格上是数字"。</p>
     */
    public String pe$beeStatusKey() {
        return pe$beeStatusKey(pe$beeStatus());
    }

    /** {@link #pe$beeStatusKey()} 的静态一半：给窗格用，它手上只有端口的那个码。 */
    public static String pe$beeStatusKey(int status) {
        return "pe.gt.hatch.gui.bee_status_" + (status < 0 || status >= BEE_STATUS_COUNT ? BEE_STATUS_COUNT - 1 : status);
    }

    /**
     * 二十三条状态的英文回退句；页与窗格共用这一张表，于是没翻译的客户端读到的仍是一句话（而不是一个数字）。
     * 顺序就是端口的 {@code PE_BEE_STATUS_IDLE}..{@code PE_BEE_STATUS_NOT_PURE}。
     */
    public static String pe$beeStatusFallback(int status) {
        switch (status) {
            case MTEHatchBeePort.PE_BEE_STATUS_IDLE:
                return "Idle";
            case MTEHatchBeePort.PE_BEE_STATUS_OK:
                return "Done";
            case MTEHatchBeePort.PE_BEE_STATUS_ROLE_OFF:
                return "This row is switched off";
            case MTEHatchBeePort.PE_BEE_STATUS_NO_FORESTRY:
                return "Forestry is not installed";
            case MTEHatchBeePort.PE_BEE_STATUS_EMPTY_SLOT:
                return "An input slot is empty";
            case MTEHatchBeePort.PE_BEE_STATUS_NOT_A_BEE:
                return "That stack is not a bee";
            case MTEHatchBeePort.PE_BEE_STATUS_NO_MUTATION:
                return "Those two bees have no mutation";
            case MTEHatchBeePort.PE_BEE_STATUS_MUTATION_BLOCK:
                return "The mutation needs its block in slot D";
            case MTEHatchBeePort.PE_BEE_STATUS_OUTPUT_BUSY:
                return "The output slot is busy";
            case MTEHatchBeePort.PE_BEE_STATUS_BUILD_FAILED:
                return "The bee could not be built";
            case MTEHatchBeePort.PE_BEE_STATUS_UNRESOLVED_ALLELE:
                return "An allele is unresolved";
            case MTEHatchBeePort.PE_BEE_STATUS_NO_EMC:
                return "Not enough EMC";
            case MTEHatchBeePort.PE_BEE_STATUS_GATE:
                return "The ten second gate is still running";
            case MTEHatchBeePort.PE_BEE_STATUS_POPULATION_FULL:
                return "The population already holds three species";
            case MTEHatchBeePort.PE_BEE_STATUS_EMPTY_ROW:
                return "That population row is empty";
            case MTEHatchBeePort.PE_BEE_STATUS_NEEDS_PAIR:
                return "This needs a drone and a princess";
            case MTEHatchBeePort.PE_BEE_STATUS_WRONG_VARIANT:
                return "Wrong bee type in that slot";
            case MTEHatchBeePort.PE_BEE_STATUS_NO_ALLELES:
                return "No allele is registered for that chromosome";
            case MTEHatchBeePort.PE_BEE_STATUS_OUTPUT_REFUSED:
                return "The output slot refused the stack";
            case MTEHatchBeePort.PE_BEE_STATUS_NO_PRODUCT:
                return "The registry lists no product for that species, so nothing was consumed";
            case MTEHatchBeePort.PE_BEE_STATUS_PAYOUT_TRUNCATED:
                return "That second's payout hit the stack cap with combs owed, so the population did not advance";
            case MTEHatchBeePort.PE_BEE_STATUS_NOT_PURE:
                return "The genome could not be made pure; the slot is unchanged";
            default:
                return "That request was refused";
        }
    }

    /** 控件带的第一个行（六个页签那一行）的顶边，容器坐标。 */
    public int beeTabTop() {
        return pe$itemsBottom() + BEE_GAP;
    }

    /** 控件带里第 {@code row} 行的顶边（0 是页签下面第一行），容器坐标。 */
    public int beeRowTop(int row) {
        return beeTabTop() + BEE_TAB_ROW + BEE_ROW_GAP + row * BEE_ROW_STRIDE;
    }

    /** 控件带一行能有多宽：左右各留 {@link #GRID_X}，与格区同一个左边。 */
    public int beeRowWidth() {
        return guiWidth() - 2 * GRID_X;
    }

    /** 两列里第 {@code column} 列的左边，容器坐标（GUI 再加 {@code guiLeft}）。 */
    public int beeColumnX(int column) {
        return GRID_X + column * (beeColumnWidth() + BEE_COLUMN_GAP);
    }

    /** 一列的宽度：两列等分，中间留 {@link #BEE_COLUMN_GAP}。 */
    public int beeColumnWidth() {
        return (beeRowWidth() - (BEE_COLUMNS - 1) * BEE_COLUMN_GAP) / BEE_COLUMNS;
    }

    /** 页上<b>选中</b>的类型下标，-1 = 还没选（{@code PE_NODE_TYPE_SELECT} 写它，应用读它）。 */
    public int pe$nodeSelect() {
        return nodeSelect;
    }

    /** 节点<b>当前</b>的类型下标，-1 = 这一侧还不知道；页上用它高亮“现在是哪一种”。 */
    public int pe$nodeTypeView() {
        return nodeTypeView;
    }

    /** 五个开关里的一个，参数是 {@code NODE_BIT_*}。 */
    public boolean pe$nodeBit(int bit) {
        return (nodeBits & bit) != 0;
    }

    /** 视界半径的数值，0..32；{@code 16} 是神秘时代原生，页上把它与其它值分开显示。 */
    public int pe$nodeRadius() {
        return nodeRadius;
    }

    /** 绑定的是不是充能节点（无限源质）：两个稳定器开关与视界半径在它上面都置灰。 */
    public boolean pe$nodeEnergized() {
        return (nodeBits & NODE_BIT_ENERGIZED) != 0;
    }

    /**
     * 视界半径这一行能不能按：本页在、端口在、节点是<b>饥饿的普通节点</b>。充能节点没有饥饿的吞方块那一半
     * （无限源质），普通节点不是 {@code HUNGRY} 就没有半径可言——两件事在页上各有各的原因句。
     */
    public boolean pe$nodeRadiusUsable() {
        return pe$nodeAnchorPage() && !pe$nodeEnergized() && pe$nodeHungry();
    }

    /** 节点是不是 {@code HUNGRY}：视界半径那一条的依赖，页上用它决定置灰并给出原因。 */
    public boolean pe$nodeHungry() {
        return nodeTypeView >= 0 && nodeTypeView < PeNodeAnchorCore.PE_TYPES.length
            && PeNodeAnchorCore.PE_TYPE_HUNGRY.equals(PeNodeAnchorCore.PE_TYPES[nodeTypeView]);
    }

    /** 六行里的第 {@code index} 行：那种原初源质在节点上还有多少（顺序同 {@code PeThaumcraftNodeLink#PE_PRIMAL}）。 */
    public int pe$nodeAspect(int index) {
        return index >= 0 && index < nodeAspects.length ? nodeAspects[index] : 0;
    }

    /** 一次结算的代价：六种原初源质各要多少（{@code PeHeavenlyResearchTable#PE_PRIMAL_COST}）。 */
    public int pe$researchCost() {
        return PeHeavenlyResearchTable.PE_PRIMAL_COST;
    }

    /** 角色 55 那一页下面有没有控制块：<b>只看族</b>，与角色 3 的流体块同一条规则，窗口高度不随端口到达而变。 */
    public boolean pe$nodeBlockReserved() {
        return family == FAMILY_NODE_ANCHOR;
    }

    /** 控制块的第一行（类型列表 + 应用）：格区下面那一条带。 */
    public int nodeBlockTop() {
        return pe$itemsBottom() + NODE_GAP;
    }

    /** 控制块的第 {@code row} 行按钮：0 类型列表、1 五个开关。 */
    public int nodeRowTop(int row) {
        return nodeBlockTop() + row * NODE_ROW;
    }

    /** 置灰原因的第 {@code index} 行（0/1），在两行按钮下面。 */
    public int nodeReasonTop(int index) {
        return nodeBlockTop() + 2 * NODE_ROW + index * NODE_TEXT;
    }

    /** 那一行“这一页怎么用”，在最后。 */
    public int nodeHintTop() {
        return nodeBlockTop() + 2 * NODE_ROW + 2 * NODE_TEXT;
    }

    /** 角色 56 那一页下面的六行源质块，同样是“只看族”的保留。 */
    public boolean pe$aspectBlockReserved() {
        return family == FAMILY_HEAVENLY_RESEARCH;
    }

    /** 源质块的第一行。 */
    public int aspectBlockTop() {
        return pe$itemsBottom() + NODE_GAP;
    }

    /** 源质块的第 {@code row} 行：三行两种源质，第四行是说明。 */
    public int aspectRowTop(int row) {
        return aspectBlockTop() + row * ASPECT_ROW;
    }

    // ---------------------------------------------------------------- server side page switching

    /**
     * 角色 57/58 的十四个动作，顺序与 {@link PEGTHatchNetwork#PE_BEE_PURIFY} 起的那十四个编号一字不差地对应。
     *
     * <p><b>一张表，不写两遍。</b>页发的是 op 编号，端口收的是它自己的 action 常数值，两者之间只允许存在这一行映射；
     * 下标由 {@code op - PE_BEE_PURIFY} 算出，所以"顺序即契约"——挪动任何一行的位置都会把动作接错。</p>
     */
    private static final byte[] BEE_ACTIONS = { MTEHatchBeePort.PE_BEE_ACT_PURIFY,
        MTEHatchBeePort.PE_BEE_ACT_MODIFY_APPLY, MTEHatchBeePort.PE_BEE_ACT_EQUIVALIZE,
        MTEHatchBeePort.PE_BEE_ACT_DUPLICATE, MTEHatchBeePort.PE_BEE_ACT_SEND, MTEHatchBeePort.PE_BEE_ACT_TAB,
        MTEHatchBeePort.PE_BEE_ACT_CYCLE, MTEHatchBeePort.PE_BEE_ACT_ALLELE, MTEHatchBeePort.PE_BEE_ACT_BEETYPE,
        MTEHatchBeePort.PE_BEE_ACT_FREEZE, MTEHatchBeePort.PE_BEE_ACT_EXTINCT, MTEHatchBeePort.PE_BEE_ACT_MERCY,
        MTEHatchBeePort.PE_BEE_ACT_KILL_SIX, MTEHatchBeePort.PE_BEE_ACT_CROSS };

    /**
     * 蜂巢那一页现在能不能按：本族、端口已建、方块还带着<b>这一行</b>并且开着，端口自己也 functional。
     *
     * <p>{@code bee.role() != role} 那一条是"两行共用一个 id"的代价：一扇手搓的窗不能借角色 57 的身份去驱动角色 58
     * 的仓，反过来也一样。</p>
     */
    private boolean pe$beePageLive() {
        final HatchRole role = pe$beeRole();
        if (family != FAMILY_BEE || bee == null || role == null) return false;
        if (bee.role() != role) return false;
        return host.pe$isRegistered(role) && host.pe$roleEnabled(role) && bee.functional();
    }

    /**
     * One press of a bee page. <b>Nothing is taken from the window's own copy:</b> the row, the port, the block's switch
     * and the port's function are re-read on the server, and the action is mapped through {@link #BEE_ACTIONS}. The value
     * is the port's to validate - it encodes a row and a direction, and a hand-written {@code (row << 16) | -1} is
     * answered with {@code BAD_REQUEST} and a status line rather than by corrupting a picker.
     */
    private void pe$applyBee(byte op, int value) {
        if (!pe$beePageLive()) return;
        // 两条行各自的那一半：灭绝只属于红物质那一行，安乐只属于天界那一行。手搓的另一半在这里就退回去。
        if (op == PEGTHatchNetwork.PE_BEE_EXTINCT && pe$beeCelestial()) return;
        if (op == PEGTHatchNetwork.PE_BEE_MERCY && !pe$beeCelestial()) return;
        // 页上只有一个"确定"键，它的含义是<b>当前页签</b>给的；页签也是服务端的。一个"刚换完页签就按确定"的竞态在这里
        // 被挡住，而不是让纯化去跑修改、动错格里的那只蜂。
        if (!pe$beeConfirmMatches(op, bee.pe$opTab())) return;
        bee.pe$apply(BEE_ACTIONS[op - PEGTHatchNetwork.PE_BEE_PURIFY], value);
        // 这一按没有移动任何页状态（槽表在六个页签上都一样），所以要推的只有快照——立刻推一次，于是拒绝也在这一帧就
        // 写在页上，而不是等下一个整秒。
        pe$syncBee();
    }

    /** 三个"确定"键与它们各自的页签（0 纯化、1 修改、2 离析）；其它命令与页签无关，一律放行。 */
    private static boolean pe$beeConfirmMatches(byte op, int tab) {
        if (op == PEGTHatchNetwork.PE_BEE_PURIFY) return tab == 0;
        if (op == PEGTHatchNetwork.PE_BEE_MODIFY) return tab == 1;
        if (op == PEGTHatchNetwork.PE_BEE_EQUALIZE) return tab == 2;
        return true;
    }

    /**
     * Applies one page request of {@link PEGTHatchNetwork}. Server side only: the caller has already resolved this
     * container from {@code player.openContainer} and checked the block coordinates.
     */
    public void pe$applyRequest(byte op, int value, String text) {
        // 角色 57/58 的十四个动作先走：它们只改端口自己的状态，改不了本容器的页与种类，所以不落到下面那条尾巴上。
        if (op >= PEGTHatchNetwork.PE_BEE_PURIFY && op <= PEGTHatchNetwork.PE_BEE_CROSS) {
            pe$applyBee(op, value);
            return;
        }
        switch (op) {
            case PEGTHatchNetwork.PE_STOCK_AUTO:
                if (pe$stockingPageLive()) {
                    stocking.pe$setAutomatic(!stocking.pe$automatic());
                    fluidSyncTickdown = 0;
                }
                return;
            case PEGTHatchNetwork.PE_STOCK_ORE_FILTER:
                if (pe$stockingPageLive()) { stocking.pe$setOreFilter(text); fluidSyncTickdown = 0; }
                return;
            case PEGTHatchNetwork.PE_INPUT_CIRCUIT_STEP:
                pe$stepInputCircuit(value);
                return;
            case PEGTHatchNetwork.PE_STOCK_ITEM_CLICK:
                if (!pe$stockingPageLive()) return;
                final int item = pe$stockingCell(value >>> 2);
                if (item >= 0) pe$stockingClick(item, value & 1, value >>> 1 & 1, player);
                return;
            case PEGTHatchNetwork.PE_STOCK_FLUID_CLICK:
                if (!pe$stockingPageLive()) return;
                final int fluid = pe$stockingCell(value);
                if (fluid < 0) return;
                if ("group".equals(text)) stocking.pe$cycleSlotCode(fluid);
                else if ("clear".equals(text) || "set".equals(text) && player.inventory.getItemStack() == null) {
                    stocking.pe$declareFluid(fluid, null);
                } else if ("set".equals(text)) {
                    pe$applyStockingDrop(true, value, player.inventory.getItemStack());
                }
                fluidSyncTickdown = 0;
                return;
            case PEGTHatchNetwork.PE_PAGE_PATTERNS:
                // The three pattern pages exist in the pattern window only; a hand-crafted request on another window
                // must not be able to switch it to a page whose slot objects do not exist there.
                if (family != FAMILY_PATTERN) return;
                kind = KIND_PATTERNS;
                matchIndex = -1;
                break;
            case PEGTHatchNetwork.PE_PAGE_PREV:
                if (!pe$pagesMoveable()) return;
                stepPage(-1);
                break;
            case PEGTHatchNetwork.PE_PAGE_NEXT:
                if (!pe$pagesMoveable()) return;
                stepPage(1);
                break;
            case PEGTHatchNetwork.PE_PAGE_SHARED:
                if (family != FAMILY_PATTERN) return;
                kind = KIND_SHARED;
                matchIndex = -1;
                break;
            case PEGTHatchNetwork.PE_PAGE_PER:
                if (family != FAMILY_PATTERN) return;
                if (value >= 0 && value < patternCount()) {
                    kind = KIND_PER_PATTERN;
                    patternIndex = value;
                    matchIndex = -1;
                }
                break;
            case PEGTHatchNetwork.PE_PAGE_SEARCH:
                if (family != FAMILY_PATTERN) return;
                search(text);
                break;
            case PEGTHatchNetwork.PE_PARAM_PERCENT:
                pe$applyPercent(value);
                break;
            case PEGTHatchNetwork.PE_PARAM_LOCK_TICKS:
                pe$applyLockTicks(value);
                break;
            case PEGTHatchNetwork.PE_PARAM_LOCK_ONOFF:
                pe$applyLock(value != 0);
                break;
            case PE_STOCK_MULTIPLIER:
                pe$applyStockMultiplier(text);
                break;
            case PE_STOCK_REFRESH:
                pe$applyStockRefresh(text);
                break;
            case PE_STOCK_MIN:
                pe$applyStockMin(text);
                break;
            case PE_PARAM_PERCENT_TEXT:
                pe$applyPercentText(text);
                break;
            case PE_PARAM_LOCK_TEXT:
                pe$applyLockTicksText(text);
                break;
            // ------------------------------------------------ roles 55 and 56
            case PEGTHatchNetwork.PE_NODE_TYPE_SELECT:
                // 第一段（只选中，不应用）：存进本窗口自己的临时字段 nodeSelect，节点一个字节都没动。
                // 复验：本族这一页在、下标在 PE_TYPES 之内——一个手搓的 42 号类型不许被记住，更不许被应用。
                if (!pe$nodeAnchorPage() || value < 0 || value >= PeNodeAnchorCore.PE_TYPES.length) return;
                nodeSelect = value;
                break;
            case PEGTHatchNetwork.PE_NODE_TYPE_APPLY:
                // 第二段（应用）：把选中的那一种交给端口。**只有类型真的改变才扣上限**——这条规则在端口里
                // （PeNodeAnchorCore#pe$switches + PeThaumcraftNodeLink#pe$setNodeTypeAt），容器这一层不再算一遍。
                // 复验：本族这一页在、端口仍然 functional（角色开着、神秘时代在）、选中值仍然合法。
                if (!pe$nodeAnchorPage() || !nodeAnchor.functional()) return;
                if (nodeSelect < 0 || nodeSelect >= PeNodeAnchorCore.PE_TYPES.length) return;
                nodeAnchor.pe$setNodeType(PeNodeAnchorCore.PE_TYPES[nodeSelect]);
                pe$refreshNodeView();
                break;
            case PEGTHatchNetwork.PE_NODE_REFINED:
                // 精炼：真规则（每秒回填），复验与其它开关同一条。
                if (!pe$nodeAnchorPage() || !nodeAnchor.functional()) return;
                nodeAnchor.pe$setRefined(value != 0);
                pe$refreshNodeView();
                break;
            case PEGTHatchNetwork.PE_NODE_CHARGED:
                if (!pe$nodeAnchorPage() || !nodeAnchor.functional()) return;
                nodeAnchor.pe$setCharged(value != 0);
                pe$refreshNodeView();
                break;
            case PEGTHatchNetwork.PE_NODE_STABILISED:
                // 稳定化是“高级稳定化”的前置，所以它自己只需本页与端口。
                if (!pe$nodeAnchorPage() || !nodeAnchor.functional()) return;
                nodeAnchor.pe$setStabilised(value != 0);
                pe$refreshNodeView();
                break;
            case PEGTHatchNetwork.PE_NODE_STABILISED_ADVANCED:
                // 依赖复验（服务端）：PeNodeAnchorCore.pe$advancedAllowed —— 稳定化没开就不许开，关掉永远允许。
                // 拒绝时把原因写在端口自己的状态行里（pe$setStabilisedAdvanced），页上同一行灰着并按同一条规则给出原因。
                if (!pe$nodeAnchorPage() || !nodeAnchor.functional()) return;
                if (!PeNodeAnchorCore.pe$advancedAllowed(nodeAnchor.pe$stabilised(), value != 0)) return;
                nodeAnchor.pe$setStabilisedAdvanced(value != 0);
                pe$refreshNodeView();
                break;
            case PEGTHatchNetwork.PE_NODE_VIEW_RADIUS:
                // 老编号（47）：布尔时代的"开/关"。今天它只表示"回到原生 16"与"关掉（0）"，数值本身走下面两条。
                if (!pe$nodeAnchorPage() || !nodeAnchor.functional()) return;
                nodeAnchor.pe$setViewRadius(value != 0 ? PeNodeAnchorCore.PE_RADIUS_NATIVE : PeNodeAnchorCore.PE_RADIUS_MIN);
                pe$refreshNodeView();
                break;
            case PEGTHatchNetwork.PE_NODE_RADIUS_DOWN:
            case PEGTHatchNetwork.PE_NODE_RADIUS_UP: {
                // 复验（服务端）：本页 + 端口 + 节点是饥饿的普通节点；夹紧与步进都在 PeNodeAnchorCore 里，这里只递一步。
                if (!pe$nodeAnchorPage() || !nodeAnchor.functional()) return;
                if (!pe$nodeRadiusUsable()) return;
                final int step = op == PEGTHatchNetwork.PE_NODE_RADIUS_UP ? 1 : -1;
                nodeAnchor.pe$setViewRadius(PeNodeAnchorCore.pe$radiusStep(nodeAnchor.pe$viewRadius(), step));
                pe$refreshNodeView();
                break;
            }
            default:
                return;
        }
        applyLayout();
        // The page state goes out before the slot contents, and that order is the point: a slot update names a position
        // in inventorySlots and every side computes the absolute index from the page it currently has. Vanilla's pass
        // inside detectAndSendChanges runs first, so without this push a page turn would hand the client the new page's
        // stacks while it still addressed the old page's indices - which writes into the wrong buffer slot.
        pe$pushPageState();
        detectAndSendChanges();
    }

    /** Pushes the page state of this window to every listener and marks it as sent (see {@link #pe$applyRequest}). */
    private void pe$pushPageState() {
        for (Object crafter : crafters) {
            final ICrafting listener = (ICrafting) crafter;
            listener.sendProgressBarUpdate(this, BAR_KIND, kind);
            listener.sendProgressBarUpdate(this, BAR_PAGE, page);
            listener.sendProgressBarUpdate(this, BAR_PATTERN, patternIndex);
            listener.sendProgressBarUpdate(this, BAR_MATCH, matchIndex);
            pe$pushInputView(listener);
            if (family == FAMILY_STOCKING && sentPage != page) {
                // Vanilla compares visible stacks across pages. Even equal stacks must be sent to the new destination.
                for (int i = 0; i < contentSlots; i++) listener.sendSlotContents(this, i, content[i].getStack());
            }
        }
        sentKind = kind;
        sentPage = page;
        sentPattern = patternIndex;
        sentMatch = matchIndex;
    }

    /** Which windows have more than one page to walk: the two pattern lists, the stocking buffer and role 51's slots. */
    private boolean pe$pagesMoveable() {
        return family == FAMILY_PATTERN || family == FAMILY_STOCKING || family == FAMILY_BLOOD_PATTERN
            || family == FAMILY_VIOLENT_MOON
            // Role 45: the page is which of the row's two ports the window shows, so it pages like the lists above.
            || family == FAMILY_ENDOFLAME_PORTS
            // 角色 48 的两页是两个 3x9 区（角色 47 只有一页，pageCount 为 1，箭头自己就是灰的）。
            || family == FAMILY_ALCHEMY_CHAMBERS
            // 两个神秘时代核心同样一区一页：多区的档才有下一页，单区档的箭头自己就是灰的。
            || family == FAMILY_ARCANE_CHAMBERS
            || family == FAMILY_CRUCIBLE_CHAMBERS
            // 角色 54 的 5 页是那 135 格样板区的 5 个窗口：不走这一条，箭头永远是灰的，第 2 页根本到不了。
            || family == FAMILY_INFUSION_CHAMBERS;
        // 角色 55/56 <b>不在这里</b>：两族各一格一页（pageCount 与 pe$pageSize 都答 1），翻页没有下一页可去，
        // 把这两族写进来只会让一对永远无效的箭头亮着。
    }

    private void stepPage(int delta) {
        // The page moves first and the kind follows it, because role 45's kind is the port the page shows - the one family
        // here whose kind depends on the page and not on the family alone. Every other family's kind is unchanged.
        final int next = Math.max(0, Math.min(pageCount() - 1, page + delta));
        if (family == FAMILY_STOCKING && page != next) {
            pe$advanceInputView();
            fluidSyncTickdown = 0;
        }
        page = next;
        // A stocking window pages its own buffer; the two pattern windows step their own list, role 41's included - and role
        // 51's kind is its own, so a page turn must not drop it back to KIND_PATTERNS.
        // 一族一种格子，翻页只移动窗口、不换种类：整条映射只有 ChamberPage.pageKind 一份，角色 45 按页分端口所以先答。
        kind = family == FAMILY_ENDOFLAME_PORTS ? pe$endoflameKindAt(next) : ChamberPage.pageKind(family);
        matchIndex = -1;
    }

    /**
     * Role 8's time multiplier: {@code requested} is the number the page asks for, and it is validated here rather than
     * trusted - the window, the role and the range are all re-checked, and the block's setter is the second clamp.
     *
     * <p>The range is this block's own, so the same request means different things on the three tiers: a hand built
     * message that names a value outside it is clamped and written back into the field the window shows, so the client
     * ends up with the number the server actually stored instead of its own guess.</p>
     */
    private void pe$applyPercent(int requested) {
        if (family != FAMILY_MAINTENANCE || !pe$maintenancePageLive() || (maintenanceEdit & EDIT_PERCENT) == 0) return;
        final int min = host.pe$maintenanceMinPercent();
        final int max = host.pe$maintenanceMaxPercent();
        final int clamped = Math.max(min, Math.min(max, requested));
        if (clamped != requested) pe$warnClamp("multiplier", requested, clamped, min, max);
        host.pe$setMaintenancePercent(clamped);
        maintenancePercent = host.pe$maintenancePercent();
    }

    /** Role 8's lock, in ticks; the same gate and the same two clamps as {@link #pe$applyPercent}. */
    private void pe$applyLockTicks(int requested) {
        if (family != FAMILY_MAINTENANCE || !pe$maintenancePageLive() || (maintenanceEdit & EDIT_LOCK) == 0) return;
        final int min = PEMaintenanceDuration.PE_MIN_LOCK_TICKS;
        final int max = PEMaintenanceDuration.PE_MAX_LOCK_TICKS;
        final int clamped = PEMaintenanceDuration.pe$clampLockTicks(requested);
        if (clamped != requested) pe$warnClamp("lock ticks", requested, clamped, min, max);
        host.pe$setMaintenanceLockTicks(clamped);
        maintenanceLockTicks = host.pe$maintenanceLockTicks();
    }

    /** Role 8's lock switch: a boolean, so the only clamp is the block's own support for it. */
    private void pe$applyLock(boolean requested) {
        if (family != FAMILY_MAINTENANCE || !pe$maintenancePageLive() || (maintenanceEdit & EDIT_LOCK) == 0) return;
        host.pe$setMaintenanceLock(requested);
        maintenanceLock = host.pe$maintenanceLock() ? 1 : 0;
    }

    /**
     * Role 8's multiplier as the player typed it. The text is untrusted like every other request: empty or unparseable
     * leaves the stored value alone, a number outside the int range lands on its near end, and the tier's own range is
     * not re-implemented here - the block's setter clamps it and reports the clamp. The value is read back afterwards, so
     * the field the page shows is the number the block really holds.
     */
    private void pe$applyPercentText(String text) {
        if (family != FAMILY_MAINTENANCE || !pe$maintenancePageLive() || (maintenanceEdit & EDIT_PERCENT) == 0) return;
        final Integer requested = pe$parseInt(text);
        if (requested == null) return;
        host.pe$setMaintenancePercent(requested);
        maintenancePercent = host.pe$maintenancePercent();
    }

    /** The lock's tick count of {@link #pe$applyPercentText}: the same parse, the same gate, the same read back. */
    private void pe$applyLockTicksText(String text) {
        if (family != FAMILY_MAINTENANCE || !pe$maintenancePageLive() || (maintenanceEdit & EDIT_LOCK) == 0) return;
        final Integer requested = pe$parseInt(text);
        if (requested == null) return;
        host.pe$setMaintenanceLockTicks(requested);
        maintenanceLockTicks = host.pe$maintenanceLockTicks();
    }

    /** The one warning line this window spends on out of range requests (see {@link #pe$applyPercent}). */
    private void pe$warnClamp(String what, int requested, int clamped, int min, int max) {
        if (maintenanceClampWarned) return;
        maintenanceClampWarned = true;
        PELogger.logWarn(
            "Maintenance page of " + host.getClass()
                .getSimpleName() + ": " + what + " " + requested + " is outside " + min + ".." + max + ", so "
                + clamped + " was applied");
    }

    /** The role 8 page only edits while the role is switched on, on this very block. */
    private boolean pe$maintenancePageLive() {
        return host != null && host.pe$isRegistered(HatchRole.MAINTENANCE) && host.pe$roleEnabled(HatchRole.MAINTENANCE);
    }

    /** Jumps to the page holding the first pattern that matches; no match leaves the page where it was. */
    private void search(String text) {
        final String query = text == null ? "" : text.trim();
        kind = KIND_PATTERNS;
        if (query.isEmpty()) {
            matchIndex = -1;
            page = 0;
            return;
        }
        // pe$find/pe$matches walk the port's own slots and labels (port:1526, :1546, :1561), so the jump is decided by
        // the same rule the old list window used.
        final int hit = pattern == null ? -1 : pattern.pe$find(query, 0);
        matchIndex = hit;
        if (hit >= 0) page = Math.max(0, Math.min(pageCount() - 1, hit / PATTERN_PAGE));
    }

    /** True when this container is the one that was opened on the block at those coordinates. */
    public boolean pe$isFor(EntityPlayer player, int x, int y, int z) {
        return player == this.player && x == this.x && y == this.y && z == this.z;
    }

    public int pe$x() {
        return x;
    }

    public int pe$y() {
        return y;
    }

    public int pe$z() {
        return z;
    }

    // ---------------------------------------------------------------- sync

    @Override
    public void addCraftingToCrafters(ICrafting crafting) {
        super.addCraftingToCrafters(crafting);
        crafting.sendProgressBarUpdate(this, BAR_KIND, kind);
        crafting.sendProgressBarUpdate(this, BAR_PAGE, page);
        crafting.sendProgressBarUpdate(this, BAR_PATTERN, patternIndex);
        crafting.sendProgressBarUpdate(this, BAR_MATCH, matchIndex);
        crafting.sendProgressBarUpdate(this, BAR_PERCENT, maintenancePercent);
        crafting.sendProgressBarUpdate(this, BAR_LOCK_TICKS_LO, maintenanceLockTicks & LOCK_LOW_MASK);
        crafting.sendProgressBarUpdate(this, BAR_LOCK_TICKS_HI, maintenanceLockTicks >>> 16 & LOCK_LOW_MASK);
        crafting.sendProgressBarUpdate(this, BAR_LOCK, maintenanceLock);
        crafting.sendProgressBarUpdate(this, BAR_MAINT_EDIT, maintenanceEdit);
        crafting.sendProgressBarUpdate(this, BAR_STOCK_STATUS, stockStatus);
        pe$pushInputView(crafting);
        sentInputCircuit = -2;
        pe$syncInputCircuit();
        pe$pushStockParams(null);
        // 角色 54 的两个计数：窗口刚打开时这一侧是 0，第一帧就该是服务端的真值；哨兵退回 -1，所以这一推必发。
        sentInfusionPedestals = -1;
        sentInfusionStabilisers = -1;
        pe$pushInfusionCounters(null);
        sentKind = kind;
        sentPage = page;
        sentPattern = patternIndex;
        sentMatch = matchIndex;
        sentPercent = maintenancePercent;
        sentLockTicks = maintenanceLockTicks;
        sentLock = maintenanceLock;
        sentEdit = maintenanceEdit;
        sentStockMultiplier = stockMultiplier;
        sentStockRefresh = stockRefresh;
        sentStockMin = stockMin;
        sentStockStatus = stockStatus;
        // A window that has just opened knows nothing about the fluid stock yet: forget what was pushed elsewhere and
        // push on the next tick, instead of waiting for the buffer to change.
        sentFluidNames = null;
        sentFluidAmounts = null;
        sentFluidTotal = -1;
        fluidSyncTickdown = 0;
        // 蜂巢快照同一条：一个新窗口还没收到过任何一份，所以对照物清空，下一拍必推（见 pe$syncBee）。
        beeSent = null;
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        // 角色 55/56：先读一次端口的现状（节点类型、五个位、六格源质），再按变化推给窗口。选中值不在这里读，
        // 它只由玩家在页上点出来（PE_NODE_TYPE_SELECT），服务端是它唯一的写入方。
        if (family == FAMILY_NODE_ANCHOR || family == FAMILY_HEAVENLY_RESEARCH) pe$refreshNodeView();
        boolean dirty = false;
        for (Object crafter : crafters) {
            final ICrafting listener = (ICrafting) crafter;
            if (kind != sentKind) listener.sendProgressBarUpdate(this, BAR_KIND, kind);
            if (page != sentPage) listener.sendProgressBarUpdate(this, BAR_PAGE, page);
            if (patternIndex != sentPattern) listener.sendProgressBarUpdate(this, BAR_PATTERN, patternIndex);
            if (matchIndex != sentMatch) listener.sendProgressBarUpdate(this, BAR_MATCH, matchIndex);
            if (maintenancePercent != sentPercent) listener.sendProgressBarUpdate(this, BAR_PERCENT, maintenancePercent);
            if (maintenanceLockTicks != sentLockTicks) {
                listener.sendProgressBarUpdate(this, BAR_LOCK_TICKS_LO, maintenanceLockTicks & LOCK_LOW_MASK);
                listener.sendProgressBarUpdate(this, BAR_LOCK_TICKS_HI, maintenanceLockTicks >>> 16 & LOCK_LOW_MASK);
            }
            if (maintenanceLock != sentLock) listener.sendProgressBarUpdate(this, BAR_LOCK, maintenanceLock);
            if (maintenanceEdit != sentEdit) listener.sendProgressBarUpdate(this, BAR_MAINT_EDIT, maintenanceEdit);
            // The page's own refusal notice: it is the same for every listener, so the record is marked with the others.
            if (stockStatus != sentStockStatus) listener.sendProgressBarUpdate(this, BAR_STOCK_STATUS, stockStatus);
            dirty |= pe$pushNodeState(listener);
            dirty |= kind != sentKind || page != sentPage || patternIndex != sentPattern || matchIndex != sentMatch;
            dirty |= maintenancePercent != sentPercent || maintenanceLockTicks != sentLockTicks
                || maintenanceLock != sentLock
                || maintenanceEdit != sentEdit;
            if (stocking != null
                && (stockMultiplier != sentStockMultiplier || stockRefresh != sentStockRefresh
                    || stockMin != sentStockMin)) {
                pe$pushStockParams(listener);
                dirty = true;
            }
        }
        if (dirty) {
            sentKind = kind;
            sentPage = page;
            sentPattern = patternIndex;
            sentMatch = matchIndex;
            sentPercent = maintenancePercent;
            sentLockTicks = maintenanceLockTicks;
            sentLock = maintenanceLock;
            sentEdit = maintenanceEdit;
            sentNodeSelect = nodeSelect;
            sentNodeTypeView = nodeTypeView;
            sentNodeBits = nodeBits;
            System.arraycopy(nodeAspects, 0, sentNodeAspects, 0, nodeAspects.length);
        }
        pe$pushCodes();
        pe$syncFluids();
        pe$syncFluidCells();
        pe$syncInputCircuit();
        pe$syncInfusionCounters();
        pe$syncBee();
        // Role 3's three values are not change-driven across the crafters loop above (they are the same for every listener),
        // so the record is marked here as well.
        sentStockMultiplier = stockMultiplier;
        sentStockRefresh = stockRefresh;
        sentStockMin = stockMin;
        sentStockStatus = stockStatus;
    }

    /**
     * 角色 54 的 20 tick 节拍：每 {@value #INFUSION_SYNC_TICKS} tick 读一次端口那两个计数，变了才推
     * （{@link #pe$pushInfusionCounters}）。吸收本身仍是一拍一次，页上的数字一秒更新一次就够。
     */
    private void pe$syncInfusionCounters() {
        if (infusion == null || family != FAMILY_INFUSION_CHAMBERS) return;
        if (infusionSyncTickdown-- > 0) return;
        infusionSyncTickdown = INFUSION_SYNC_TICKS;
        pe$pushInfusionCounters(null);
    }

    /**
     * Reads the port's two counters and pushes them when either moved, answering "did anything go out". {@code only} is
     * one listener, or {@code null} for all of them; the timing belongs to the caller ({@link #pe$syncInfusionCounters}
     * for the twenty-tick beat, {@link #addCraftingToCrafters} for the window that has just opened).
     */
    private boolean pe$pushInfusionCounters(ICrafting only) {
        if (infusion == null) return false;
        final int pedestals = infusion.pe$pedestals();
        final int stabilisers = infusion.pe$stabilisers();
        if (pedestals == sentInfusionPedestals && stabilisers == sentInfusionStabilisers) return false;
        if (only == null) {
            for (Object crafter : crafters) pe$sendInfusionCounters((ICrafting) crafter, pedestals, stabilisers);
        } else {
            pe$sendInfusionCounters(only, pedestals, stabilisers);
        }
        sentInfusionPedestals = pedestals;
        sentInfusionStabilisers = stabilisers;
        return true;
    }

    /** The two bars of role 54's wells, on one listener. */
    private void pe$sendInfusionCounters(ICrafting listener, int pedestals, int stabilisers) {
        listener.sendProgressBarUpdate(this, BAR_INFUSION_PEDESTALS, pedestals);
        listener.sendProgressBarUpdate(this, BAR_INFUSION_STABILISERS, stabilisers);
    }

    /**
     * 角色 57/58 的快照：读一次端口的现状，与上一次推过的那一份比，<b>变了就发</b>
     * （{@link PEGTHatchNetwork.BeeSnapshot#pe$sameAs}），没变的那几拍只走一段有界的重推（{@link #BEE_RESEND_TICKS}）。
     *
     * <p>一次比较是二十来个数字，没有世界访问、没有分配以外的工作；静止的蜂巢因此一帧都不占带宽，而动一下页签、
     * 踩一格选择器或端口自己报了个新状态，都会让 {@code pe$sameAs} 立刻返回 false。听众就是这一扇窗的主人——一个容器
     * 只属于一个玩家，所以这里不必像进度条那样逐个 crafter 循环。</p>
     *
     * <p><b>为什么"变了才发"单独用不够。</b>窗口换进来的那一拍就有一份快照要推，而客户端此刻的 {@code player.openContainer}
     * 可能还是上一个窗口，那条消息会被按窗口号丢掉，页于是停在 {@code BeeSnapshot.EMPTY}（页签 0、三行"&lt;空&gt;"、
     * 状态 Idle），直到玩家自己点一下才动。所以每一份快照都领着一段重推余量，丢一次下一拍就补上；余量是有限的，补完
     * 就停，不会变成每拍一包。</p>
     */
    private void pe$syncBee() {
        if (family != FAMILY_BEE || bee == null || !(player instanceof EntityPlayerMP)) return;
        final PEGTHatchNetwork.BeeSnapshot next = PEGTHatchNetwork.BeeSnapshot.pe$of(bee);
        if (next.pe$sameAs(beeSent)) {
            pe$resendBee(next);
            return;
        }
        beeSent = next;
        // 服务端这一侧也留一份：监听服务器的单人局里，页读的就是这个对象（见 beeView）。
        beeView = next;
        beeResendTicks = BEE_RESEND_TICKS;
        PEGTHatchNetwork.sendBee((EntityPlayerMP) player, windowId, next);
    }

    /** 没变的那几拍里把同一份快照接着推：见 {@link #BEE_RESEND_TICKS}，余量归零即停。 */
    private void pe$resendBee(PEGTHatchNetwork.BeeSnapshot next) {
        if (beeResendTicks <= 0) return;
        if (beeResendTicks-- % BEE_RESEND_GAP != 0) return;
        PEGTHatchNetwork.sendBee((EntityPlayerMP) player, windowId, next);
    }

    /**
     * 客户端：把服务端刚推来的快照装进窗口。窗口 id 与容器类型已经在 {@link PEGTHatchNetwork.BeeHandler} 里核对过，这里
     * 再确认本窗口确实是蜂巢那一族——否则一份手搓的消息会把别的族的页签字段一并改掉。
     */
    public void pe$applyBeeSnapshot(PEGTHatchNetwork.BeeSnapshot snapshot) {
        if (family != FAMILY_BEE || snapshot == null) return;
        beeView = snapshot;
    }

    /**
     * 角色 55/56 的状态条：页上选中的类型、节点当前的类型、五个开关合成的一位集，以及角色 56 那六格源质。
     * 只有真的变过的那几条才发（{@link #detectAndSendChanges} 每拍调用一次）；返回“有没有变化”，由调用方决定
     * 什么时候记下已经推过的值——每个听众各推一次，所以这里不记账。
     */
    private boolean pe$pushNodeState(ICrafting listener) {
        boolean changed = false;
        if (pe$nodeAnchorPage()) {
            if (nodeSelect != sentNodeSelect) {
                listener.sendProgressBarUpdate(this, BAR_NODE_SELECT, nodeSelect);
                changed = true;
            }
            if (nodeTypeView != sentNodeTypeView) {
                listener.sendProgressBarUpdate(this, BAR_NODE_TYPE, nodeTypeView);
                changed = true;
            }
            if (nodeBits != sentNodeBits) {
                listener.sendProgressBarUpdate(this, BAR_NODE_BITS, nodeBits);
                changed = true;
            }
            if (nodeRadius != sentNodeRadius) {
                listener.sendProgressBarUpdate(this, BAR_NODE_RADIUS, nodeRadius);
                changed = true;
            }
        }
        if (pe$researchPage()) {
            for (int i = 0; i < nodeAspects.length; i++) {
                if (nodeAspects[i] == sentNodeAspects[i]) continue;
                listener.sendProgressBarUpdate(this, BAR_NODE_ASPECT_BASE + i, nodeAspects[i]);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Pushes role 3's three settings - to one listener, or to all of them when {@code only} is null - on the bars above. Values
     * that never change cost no packet: {@link #detectAndSendChanges} only calls this when one of them differs from what was
     * already sent.
     */
    private void pe$pushStockParams(ICrafting only) {
        if (stocking == null) return;
        final int capLo = (int) (stockMultiplier & 0xFFFFL);
        final int capMid = (int) (stockMultiplier >>> 16 & 0xFFFFL);
        final int capHi = (int) (stockMultiplier >>> 32 & 0xFFFFL);
        final int minLo = stockMin & 0xFFFF;
        final int minHi = stockMin >>> 16 & 0xFFFF;
        for (Object crafter : crafters) {
            final ICrafting listener = only != null ? only : (ICrafting) crafter;
            listener.sendProgressBarUpdate(this, BAR_STOCK_CAP_LO, capLo);
            listener.sendProgressBarUpdate(this, BAR_STOCK_CAP_MID, capMid);
            listener.sendProgressBarUpdate(this, BAR_STOCK_CAP_HI, capHi);
            listener.sendProgressBarUpdate(this, BAR_STOCK_REFRESH, stockRefresh);
            listener.sendProgressBarUpdate(this, BAR_STOCK_MIN_LO, minLo);
            listener.sendProgressBarUpdate(this, BAR_STOCK_MIN_HI, minHi);
            if (only != null) return;
        }
    }

    /**
     * Server side: pushes the group code of every slot of role 3's page on screen, one bar per slot, and only the ones that
     * changed.
     *
     * <p>Bars rather than a message of their own: a group is a number in {@code 0..7}, which is what
     * {@code S31PacketWindowProperty} carries, and the channel is already here and already ticked. A page move resets the
     * record so the new page arrives whole - the codes of a page the player is not looking at are neither drawn nor
     * pushed.</p>
     */
    private void pe$pushCodes() {
        if (family != FAMILY_STOCKING || stocking == null) return;
        if (!(player instanceof EntityPlayerMP)) return;
        if (codesPage != page) {
            codesPage = page;
            Arrays.fill(sentCodes, -1);
        }
        for (int local = 0; local < STOCKING_PAGE; local++) {
            final int code = stocking.pe$slotCode(page * STOCKING_PAGE + local);
            if (code == sentCodes[local]) continue;
            sentCodes[local] = code;
            for (Object crafter : crafters) {
                ((ICrafting) crafter).sendProgressBarUpdate(this, BAR_CODE_BASE + local, code);
            }
        }
    }

    /**
     * Server side: pushes role 3's fluid summary to this window, at most every {@value #FLUID_SYNC_TICKS} ticks and only
     * when it changed.
     *
     * <p>The port is the source of truth: the page state cannot carry this (vanilla's progress bars are shorts, and a
     * fluid name does not fit one), so the numbers travel as their own light message on the same channel
     * ({@link PEGTHatchNetwork#sendStockingFluids}). The client never reads the port - on that side there is no exposure to
     * read, only what arrived here.</p>
     */
    private void pe$syncFluids() {
        if (family != FAMILY_STOCKING || stocking == null || !(player instanceof EntityPlayerMP)) return;
        if (fluidSyncTickdown-- > 0) return;
        fluidSyncTickdown = FLUID_SYNC_TICKS;
        final String[] names = new String[STOCKING_PAGE * 2];
        final long[] amounts = new long[names.length];
        final long[] consumed = new long[names.length];
        Arrays.fill(names, "");
        for (int local = 0; local < STOCKING_PAGE; local++) {
            final int slot = page * STOCKING_PAGE + local;
            if (slot >= stocking.pe$slotCount()) break;
            final FluidStack marker = stocking.pe$fluidMarker(slot);
            if (marker != null && marker.getFluid() != null) names[local] = marker.getFluid().getName();
            amounts[local] = stocking.pe$previewAmount(slot, true);
            amounts[STOCKING_PAGE + local] = stocking.pe$previewAmount(slot, false);
            consumed[local] = stocking.pe$lastConsumed(slot, true);
            consumed[STOCKING_PAGE + local] = stocking.pe$lastConsumed(slot, false);
        }
        for (Object crafter : crafters) {
            if (crafter instanceof EntityPlayerMP)
                PEGTHatchNetwork.sendStockingFluids((EntityPlayerMP) crafter, windowId, page, names, amounts, consumed,
                    stocking.pe$slotCount(), stocking.pe$oreFilter(), stocking.pe$automatic());
        }
    }

    /** The client half of {@link #detectAndSendChanges}: the only place these three fields move on a client. */
    @Override
    @cpw.mods.fml.relauncher.SideOnly(cpw.mods.fml.relauncher.Side.CLIENT)
    public void updateProgressBar(int id, int value) {
        if (id == BAR_FLUID_CLICK_RECEIPT) {
            net.minecraft.client.Minecraft.getMinecraft().playerController
                .sendEnchantPacket(windowId, BAR_FLUID_CLICK_RECEIPT);
            return;
        }
        switch (id) {
            case BAR_KIND:
                if (kind != value) {
                    kind = value;
                    applyLayout();
                }
                break;
            case BAR_INPUT_VIEW_HIGH:
                inputViewHigh = (value & 0xFFFF) << 16;
                break;
            case BAR_INPUT_VIEW_LOW:
                inputView = inputViewHigh | (value & 0xFFFF);
                break;
            case BAR_INPUT_CIRCUIT:
                inputCircuit = value;
                break;
            case BAR_PAGE:
                if (page != value) {
                    page = value;
                    if (family == FAMILY_STOCKING) {
                        inputView = 0;
                        fluidSummary = PEGTHatchNetwork.FluidSummary.EMPTY;
                    }
                    applyLayout();
                }
                break;
            case BAR_PATTERN:
                if (patternIndex != value) {
                    patternIndex = value;
                    applyLayout();
                }
                break;
            case BAR_MATCH:
                matchIndex = value;
                break;
            case BAR_PERCENT:
                maintenancePercent = value;
                break;
            case BAR_LOCK_TICKS_LO:
                // Both halves are masked as unsigned: a 16 bit half that a signed short carried as a negative number
                // (0xFFFF) still reassembles into the value the server stored.
                maintenanceLockTicks = maintenanceLockTicks & ~LOCK_LOW_MASK | value & LOCK_LOW_MASK;
                break;
            case BAR_LOCK_TICKS_HI:
                maintenanceLockTicks = maintenanceLockTicks & LOCK_LOW_MASK | (value & LOCK_LOW_MASK) << 16;
                break;
            case BAR_LOCK:
                maintenanceLock = value != 0 ? 1 : 0;
                break;
            case BAR_MAINT_EDIT:
                maintenanceEdit = value;
                break;
            case BAR_STOCK_CAP_LO:
                stockMultiplier = stockMultiplier & ~0xFFFFL | value & 0xFFFFL;
                break;
            case BAR_STOCK_CAP_MID:
                stockMultiplier = stockMultiplier & ~0xFFFF0000L | (long) (value & 0xFFFF) << 16;
                break;
            case BAR_STOCK_CAP_HI:
                // Bits 0..31 are the two lower halves; only 32..47 are replaced here.
                stockMultiplier = stockMultiplier & 0xFFFFFFFFL | (long) (value & 0xFFFF) << 32;
                break;
            case BAR_STOCK_REFRESH:
                stockRefresh = value;
                break;
            case BAR_STOCK_MIN_LO:
                stockMin = stockMin & ~0xFFFF | value & 0xFFFF;
                break;
            case BAR_STOCK_MIN_HI:
                stockMin = stockMin & 0xFFFF | (value & 0xFFFF) << 16;
                break;
            case BAR_STOCK_STATUS:
                // A code, not geometry: nothing about the layout moves when it arrives.
                stockStatus = value;
                break;
            case BAR_NODE_SELECT:
                // 角色 55：服务端记下的选中值。页上高亮的就是会被应用的那一行，所以它必须从这里来。
                nodeSelect = value;
                break;
            case BAR_NODE_TYPE:
                // 节点当前的类型下标（-1 = 这一侧还不知道）。
                nodeTypeView = value;
                break;
            case BAR_NODE_BITS:
                // 五个开关合成的一位集，见 NODE_BIT_*。
                nodeBits = value;
                break;
            case BAR_NODE_RADIUS:
                // 视界半径的数值本身：位集只说"是不是 16"，数字走这一条。
                nodeRadius = value;
                break;
            case BAR_INFUSION_PEDESTALS:
                // 角色 54 的基座计数：服务端读的端口，这一侧只认这一条。
                infusionPedestals = value;
                break;
            case BAR_INFUSION_STABILISERS:
                // 同一个来源的稳定物计数。
                infusionStabilisers = value;
                break;
            default:
                // Role 3's slot codes: the whole range above BAR_CODE_BASE belongs to the page on screen.
                if (id >= BAR_CODE_BASE && id < BAR_CODE_BASE + STOCKING_PAGE) {
                    codes[id - BAR_CODE_BASE] = value;
                }
                // 角色 56 的六格源质：每一格一条进度条，顺序同 PeThaumcraftNodeLink#PE_PRIMAL。
                if (id >= BAR_NODE_ASPECT_BASE && id < BAR_NODE_ASPECT_BASE + nodeAspects.length) {
                    nodeAspects[id - BAR_NODE_ASPECT_BASE] = value;
                }
                // 角色 65/66 的流体格：每罐四条，流体 id 两半 + 存量两半，全部按无符号 16 位读回来（与上面那些
                // 两半计数的规矩相同）。罐号与内容是服务端算的，这一侧只认这几条。
                if (id >= BAR_FLUID_CELL_BASE && id < BAR_FLUID_CELL_BASE + fluidCellIds.length * FLUID_CELL_BARS) {
                    pe$applyFluidCellBar((id - BAR_FLUID_CELL_BASE) / FLUID_CELL_BARS,
                        (id - BAR_FLUID_CELL_BASE) % FLUID_CELL_BARS, value);
                }
                break;
        }
    }

    // ---------------------------------------------------------------- roles 64/65/66 (wave 25)

    /**
     * Bars one fluid cell owns: the fluid's id in two 16 bit halves and the tank's amount in two more. Vanilla's only
     * page-state channel is a {@code short} ({@link #BAR_LOCK_TICKS_LO} records why), and both numbers are wider than that,
     * so they travel the way role 8's lock does - two unsigned halves, reassembled on the reading side.
     */
    public static final int FLUID_CELL_BARS = 4;
    /**
     * First id of the fluid cells' bars: {@code BAR_FLUID_CELL_BASE + local * FLUID_CELL_BARS + part}, one group of four per
     * tank. The {@value #FLUID_CELL_COLUMNS}x{@value #FLUID_CELL_COLUMNS} page needs 100 ids, so the block starts past role
     * 3's slot codes ({@link #BAR_CODE_BASE} + {@value #STOCKING_PAGE}) and runs to 263.
     */
    private static final int BAR_FLUID_CELL_BASE = 164;

    /**
     * 角色 64 的端口，创建型 getter；方块不带这一行（缓存 0 格）或端口类型不对时答 null。写成一个方法是因为它要问两次
     * 同一件事（建 + 判类型），写成嵌套三元既读不出"哪一层是什么"，也会把 getter 调两遍。
     */
    private static MTEHatchWirelessSendPort pe$sendBusPort(MTEHatchProjectEBase host) {
        return host.pe$wirelessSendPort() instanceof MTEHatchWirelessSendPort ? (MTEHatchWirelessSendPort) host
            .pe$wirelessSendPort() : null;
    }

    /** 角色 66 的端口，同一条规矩（{@link #pe$sendBusPort}）。 */
    private static MTEHatchWirelessSendHatchPort pe$sendHatchPort(MTEHatchProjectEBase host) {
        return host.pe$wirelessSendHatchPort() instanceof MTEHatchWirelessSendHatchPort
            ? (MTEHatchWirelessSendHatchPort) host.pe$wirelessSendHatchPort()
            : null;
    }

    /** Slots of role 64's cache, or 0 when this window is not that page. */
    public int pe$sendBusSlots() {
        return sendBus == null ? 0 : sendBus.getSizeInventory();
    }

    /** Columns of role 64's grid: the same square rule role 2's manual grid uses (121 -> 11). */
    private int pe$sendBusColumns() {
        return pe$squareColumns(pe$sendBusSlots());
    }

    /** Eighteen tanks on an assembly, twenty-five on the separate fluid pages. */
    public int pe$fluidCellCount() {
        return fluidCellIds.length;
    }

    /** Per-tank capacity in mB. The assembly's own port supplies the full signed-int limit. */
    public long pe$fluidCellCapacity() {
        if (manualFluid != null) return manualFluid.pe$tankCapacity();
        if (family == FAMILY_WIRELESS_SEND_HATCH) return MTEHatchWirelessSendHatchPort.PE_TANK_SIZE;
        return 0L;
    }

    /**
     * The fluid one cell of this page shows, or {@code null} for an empty tank. On a server it is what
     * {@link #pe$syncFluidCells()} last read from the port; on a client it is what the bars carried, because a port is not a
     * tile and its tanks never cross the wire - the same rule {@link #pe$fluidSummary()} follows for role 3.
     */
    public FluidStack pe$fluidCell(int local) {
        if (local < 0 || local >= fluidCellIds.length) return null;
        final int id = fluidCellIds[local];
        final long amount = fluidCellAmounts[local];
        if (id < 0 || amount <= 0) return null;
        final Fluid fluid = FluidRegistry.getFluid(id);
        return fluid == null ? null : new FluidStack(fluid, (int) Math.min(amount, Integer.MAX_VALUE));
    }

    /** One cell's raw amount - the number the hover line prints next to the capacity. */
    public long pe$fluidCellAmount(int local) {
        return local < 0 || local >= fluidCellAmounts.length ? 0L : fluidCellAmounts[local];
    }

    /** How many tanks this window's family addresses, before the page is built. */
    private int pe$fluidCellTotal() {
        if (manualFluid != null) return manualFluid.pe$tankCount();
        if (family == FAMILY_WIRELESS_SEND_HATCH) return sendHatch == null ? 0 : pe$sendHatchTanks();
        return 0;
    }

    /**
     * The send hatch's tank count, from the port's own counter ({@code pe$tankCount}) - the length {@link #pe$tankAt}
     * indexes. It used to be the length of the array {@code getTankInfo} allocated to answer it; the counter costs nothing.
     */
    private int pe$sendHatchTanks() {
        return sendHatch == null ? 0 : sendHatch.pe$tankCount();
    }

    /**
     * One tank's content, straight off the port. <b>Only a server has one</b> - on a client the port object exists but its
     * tanks are empty, which is why the page draws from {@link #pe$fluidCell(int)} and never from here.
     */
    private FluidStack pe$tankAt(int local) {
        if (manualFluid != null) {
            final FluidStack stack = manualFluid.pe$tank(local);
            return stack == null || stack.amount <= 0 ? null : stack;
        }
        if (family == FAMILY_WIRELESS_SEND_HATCH) {
            final FluidStack stack = sendHatch == null ? null : sendHatch.pe$tank(local);
            return stack == null || stack.amount <= 0 ? null : stack;
        }
        return null;
    }

    /**
     * Writes one tank, <b>always with a fresh {@link FluidStack}</b> so nothing that still references the old one is mutated
     * behind the port's back.
     *
     * <p>Both fluid ports answer the same per-tank call now: role 65's {@code pe$setTank} and role 66's
     * {@code MTEHatchWirelessSendHatchPort#pe$setTank(int, FluidStack)}. This method only forwards, and the two edges live
     * in the ports so the two rows cannot drift: <b>a null or empty stack empties the tank</b>, and <b>no tank ever holds
     * more than its capacity</b> ({@link #pe$fluidCellCapacity()}).</p>
     *
     * <p>The write used to be an NBT round trip - {@code pe$writeToNBT} into a scratch compound, rebuild the
     * {@code NBTTagList} without this tank, {@code pe$readFromNBT} back - because role 66's port had no per-tank setter and
     * that wave was not allowed to add one. It has one now, so the round trip is gone; {@code pe$writeToNBT} /
     * {@code pe$readFromNBT} remain that port's <b>save</b> path and nothing else calls them for a single tank.</p>
     */
    private void pe$setTankAt(int local, FluidStack stack) {
        if (manualFluid != null) {
            manualFluid.pe$setTank(local, stack);
            return;
        }
        if (family == FAMILY_WIRELESS_SEND_HATCH && sendHatch != null) sendHatch.pe$setTank(local, stack);
    }

    /**
     * Server side: reads the twenty-five tanks, keeps this side's copy current for the click handlers, and pushes a tank to
     * the window <b>only when it changed</b>, at most every {@value #FLUID_SYNC_TICKS} ticks.
     */
    private void pe$syncFluidCells() {
        if (fluidCellIds.length == 0 || !(player instanceof EntityPlayerMP)) return;
        if (fluidCellTickdown-- > 0) return;
        fluidCellTickdown = FLUID_SYNC_TICKS;
        for (int local = 0; local < fluidCellIds.length; local++) {
            final FluidStack tank = pe$tankAt(local);
            final int id = tank == null || tank.getFluid() == null ? -1 : tank.getFluid().getID();
            final long amount = tank == null ? 0L : tank.amount;
            fluidCellIds[local] = id;
            fluidCellAmounts[local] = amount;
            if (id == sentFluidCellIds[local] && amount == sentFluidCellAmounts[local]) continue;
            sentFluidCellIds[local] = id;
            sentFluidCellAmounts[local] = amount;
            final int base = BAR_FLUID_CELL_BASE + local * FLUID_CELL_BARS;
            for (Object crafter : crafters) {
                final ICrafting listener = (ICrafting) crafter;
                listener.sendProgressBarUpdate(this, base, id >>> 16 & 0xFFFF);
                listener.sendProgressBarUpdate(this, base + 1, id & 0xFFFF);
                listener.sendProgressBarUpdate(this, base + 2, (int) (amount >>> 16 & 0xFFFF));
                listener.sendProgressBarUpdate(this, base + 3, (int) (amount & 0xFFFF));
            }
        }
    }

    /** Client half of {@link #pe$syncFluidCells()}: one of the four halves of one tank arrived. */
    private void pe$applyFluidCellBar(int local, int part, int value) {
        if (local < 0 || local >= fluidCellIds.length) return;
        final int half = value & 0xFFFF;
        switch (part) {
            case 0:
                fluidCellIds[local] = fluidCellIds[local] & 0xFFFF | half << 16;
                break;
            case 1:
                fluidCellIds[local] = fluidCellIds[local] & 0xFFFF0000 | half;
                break;
            case 2:
                fluidCellAmounts[local] = fluidCellAmounts[local] & 0xFFFFL | (long) half << 16;
                break;
            case 3:
                fluidCellAmounts[local] = fluidCellAmounts[local] & 0xFFFF0000L | half;
                break;
            default:
                break;
        }
    }

    /** The fluid cell behind a container slot index, or -1: only the two fluid families have any, and only the shown page. */
    private int pe$fluidCellSlot(int slotIndex) {
        if (fluidCellIds.length == 0) return -1;
        if (slotIndex < 0 || slotIndex >= contentSlots) return -1;
        final ContentSlot slot = content[slotIndex];
        if (slot == null) return -1;
        if (slot.kind() != KIND_MANUAL_FLUID && slot.kind() != KIND_WIRELESS_SEND_HATCH) return -1;
        return slot.pe$isActive() ? slot.local() : -1;
    }

    private ItemStack pe$fluidCellClick(int local, int button, int mode, EntityPlayer player) {
        if (!(player instanceof EntityPlayerMP) || mode != 0 || (button != 0 && button != 1)) return null;
        final ItemStack held = player.inventory.getItemStack();
        final PeHatchFluidClick plan = PeHatchFluidClick.plan(held, pe$tankAt(local), pe$fluidCellCapacity(),
            button == 0 && mode == 0, player.inventory.mainInventory, player.inventory.getInventoryStackLimit());
        if (plan == null) return null;
        pe$setTankAt(local, plan.tank);
        host.markDirty();
        plan.applyInventory(player.inventory.mainInventory);
        player.inventory.setItemStack(plan.cursor);
        player.inventory.markDirty();
        fluidCellTickdown = 0;
        pe$syncFluidCells();
        // C0E suppresses slot/cursor updates only AFTER slotClick returns. Send our server-only edits now.
        super.detectAndSendChanges();
        ((EntityPlayerMP) player).updateHeldItem();
        pe$requestFluidReceipt((EntityPlayerMP) player);
        return null;
    }

    // One S31/C11 receipt in flight per window. If another correction overtook that request,
    // issue the next receipt only after the first returns, so even rapid clicks have an ordered boundary.
    private void pe$requestFluidReceipt(EntityPlayerMP player) {
        if (awaitingFluidReceipt) {
            wroteAfterReceiptRequest = true;
        } else {
            awaitingFluidReceipt = true;
            player.sendProgressBarUpdate(this, BAR_FLUID_CLICK_RECEIPT, 0);
        }
    }

    @Override
    public void setPlayerIsPresent(EntityPlayer player, boolean present) {
        super.setPlayerIsPresent(player, present);
        // On a C0E mismatch vanilla sends S30 + cursor and gates further C0E/C11 until its own C0F receipt.
        if (!present) {
            awaitingFluidReceipt = false;
            wroteAfterReceiptRequest = false;
        }
    }

    @Override
    public boolean enchantItem(EntityPlayer player, int action) {
        if (action != BAR_FLUID_CLICK_RECEIPT || !awaitingFluidReceipt || !(player instanceof EntityPlayerMP))
            return super.enchantItem(player, action);
        awaitingFluidReceipt = false;
        if (wroteAfterReceiptRequest) {
            wroteAfterReceiptRequest = false;
            pe$requestFluidReceipt((EntityPlayerMP) player);
        }
        return true;
    }

    // ---------------------------------------------------------------- the container

    /**
     * Vanilla closes the window on the first mismatch, which is what a player walking away gets; the same check keeps a
     * stale container from writing into a block that is gone or has lost the role.
     */
    @Override
    public boolean canInteractWith(EntityPlayer player) {
        // The three role pages close with their role: a role switched off elsewhere must not leave a window that can still
        // write into the port it belongs to. The pattern page keeps its old rule (the handler already refuses to open it
        // without the role), so nothing about that window changes here.
        if (family != FAMILY_PATTERN && !pe$familyRoleOn()) return false;
        final IGregTechTileEntity base = host.getBaseMetaTileEntity();
        if (base == null || base.getWorld() != player.worldObj) return false;
        final TileEntity tile = base.getWorld()
            .getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity)) return false;
        if (((IGregTechTileEntity) tile).getMetaTileEntity() != host) return false;
        return player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) <= 64.0D;
    }

    @Override
    public ItemStack slotClick(int slot, int button, int mode, EntityPlayer player) {
        if (!canInteractWith(player)) return null;
        // Role 3's page never reaches vanilla's click handling. Every mode it has - take, place, swap, split, the drop key,
        // the creative clone, the double-click collection - reads a slot's stack and hands it to someone, and a marker is a
        // ghost: this gate is what makes the four port-side refusals impossible to walk around.
        if (family == FAMILY_STOCKING && slot >= 0 && slot < contentSlots) {
            // Vanilla packets carry no page binding. Only the page request may mutate these reused ghost slots.
            return player.inventory.getItemStack();
        }
        // 角色 61/62：幽灵皿格同一条规矩——点击在这一层就被吞掉，原生 Container.slotClick 从来没机会读到那一格。放进去是
        // "声明一份副本"，而原生的放置/合并假定槽位收下了，会把光标那叠清空（玩家报的"培养皿被吃掉"正是这个）。
        final int dishSlot = pe$bioVatAbsolute(slot);
        if (dishSlot >= 0) return pe$bioVatClick(dishSlot, button, mode, player);
        // 角色 65/66 的流体格：内容是罐而不是槽，原生的取放/合并全都无从下手，所以点击在这一层就结算掉
        // 客户端预测只返回 null，C0E 到达服务端后才读写罐与手持物。
        final int fluidCell = pe$fluidCellSlot(slot);
        if (fluidCell >= 0) return pe$fluidCellClick(fluidCell, button, mode, player);
        final ItemStack clicked = super.slotClick(slot, button, mode, player);
        // A second C0E can already be in flight before the first cursor S2F reaches the client.
        // Vanilla compares the pre-click slot, so even a wrong predicted cursor can receive a positive ACK.
        if (awaitingFluidReceipt && player instanceof EntityPlayerMP serverPlayer) {
            super.detectAndSendChanges();
            if (mode == 0) {
                if (slot >= contentSlots && slot < inventorySlots.size())
                    serverPlayer.sendSlotContents(this, slot, getSlot(slot).getStack());
                serverPlayer.updateHeldItem();
            } else {
                // Shift/drag/collect can predict writes across multiple slots.
                serverPlayer.sendContainerToPlayer(this);
            }
            pe$requestFluidReceipt(serverPlayer);
        }
        return clicked;
    }

    /**
     * The port slot behind content slot {@code slotIndex}, or -1 when that index addresses anything but a <b>ghost dish</b>
     * slot of roles 61/62 - the question {@link #slotClick} asks before it swallows a click. Same shape as
     * check the family, slot kind and active page before interpreting the index.
     *
     * <p><b>The radioactive slot of role 61 answers -1 on purpose</b>: it is a real slot the block really holds an item in,
     * so it must keep vanilla's own click handling and is deliberately not intercepted here.</p>
     */
    private int pe$bioVatAbsolute(int slotIndex) {
        if (family != FAMILY_BIOVAT || bioVat == null) return -1;
        if (slotIndex < 0 || slotIndex >= contentSlots) return -1;
        final ContentSlot slot = content[slotIndex];
        if (slot == null || slot.kind() != KIND_BIOVAT_PAGE) return -1;
        // A parked slot addresses nothing: only the page on screen is clickable.
        if (!slot.pe$isActive()) return -1;
        return PeBioVatSlots.dishIndex(bioVat.role(), slotIndex) < 0 ? -1 : slotIndex;
    }

    /**
     * <b>The gesture table of a ghost dish slot</b> - the same four rows the stocking page has
     * ({@link #pe$stockingClick}), with one difference in what is stored (see below).
     *
     * <table>
     * <tr><th>gesture</th><th>what happens</th></tr>
     * <tr><td>plain left click, a stack on the cursor</td><td>the slot <b>declares</b> that dish: one copy of size 1 is
     * recorded, the cursor keeps every item it had. A stack that is not a culture dish
     * ({@link PeBioVatDish}) is refused and nothing is recorded.</td></tr>
     * <tr><td>plain left click, empty cursor</td><td>nothing (there is no type to declare).</td></tr>
     * <tr><td>plain right click, or Shift + left click, on a slot that holds a dish</td><td>the record is
     * <b>cleared</b> - and nothing is handed back, because nothing was ever taken.</td></tr>
     * <tr><td>Shift + left click on an empty slot, Shift + right click, and every other mode</td><td>refused, nothing
     * moves. Vanilla's Shift click means "move this stack into that slot", which is the one thing a ghost slot must never
     * do.</td></tr>
     * </table>
     *
     * <p><b>Why the answer is the cursor stack as it was <em>before</em> the click.</b> {@code slotClick}'s return value is
     * what vanilla believes the cursor holds afterwards, so answering the pre-click stack is the whole of "the items were
     * never taken" - it is not a copy restored after a consumption, because vanilla's consumption path is never entered.</p>
     *
     * <p><b>The one difference from the stocking page.</b> A stocking slot declares a <em>type</em> (an item class, no NBT
     * that matters); a dish slot declares a <em>specific culture dish</em>, whose NBT carries the culture a Bacterial Vat
     * recipe is matched against. So the sample is kept whole (NBT included) at size one instead of being reduced to a
     * type marker.</p>
     */
    private ItemStack pe$bioVatClick(int absolute, int button, int mode, EntityPlayer player) {
        final ItemStack held = player == null ? null : player.inventory.getItemStack();
        if (bioVat == null || mode > 1 || (mode == 1 && button != 0)) return held;
        final boolean shift = mode == 1;
        final boolean occupied = bioVat.getStackInSlot(absolute) != null;
        final boolean declare = !shift && button == 0 && held != null && held.stackSize > 0;
        final boolean clear = shift ? occupied : button == 1 && occupied;
        if (!(player instanceof EntityPlayerMP)) {
            // Client side: write nothing at all. The server is the authority and pushes what it recorded on the description
            // packet, which is what the page keeps showing.
            return held;
        }
        if (clear) {
            bioVat.pe$declareDish(absolute, null);
        } else if (declare) {
            bioVat.pe$declareDish(absolute, held);
        }
        return held;
    }

    private int pe$stockingCell(int local) {
        return PeStockingDropTarget.absolute(page, local, stockingSlots(), STOCKING_PAGE);
    }

    boolean pe$applyStockingDrop(boolean fluid, int local, ItemStack sample) {
        if (!pe$stockingPageLive() || kind != KIND_STOCKING) return false;
        final int absolute = pe$stockingCell(local);
        if (absolute < 0 || sample == null || sample.stackSize <= 0 || sample.getItem() == null) return false;
        if (!fluid) return stocking.pe$declareItem(absolute, sample);
        final FluidStack marker = PeWirelessFilter.pe$fluidForMarker(sample);
        if (marker == null) return false;
        stocking.pe$declareFluid(absolute, marker);
        fluidSyncTickdown = 0;
        return true;
    }

    private void pe$stockingClick(int absolute, int button, int mode, EntityPlayer player) {
        final ItemStack held = player.inventory.getItemStack();
        final boolean empty = stocking.getStackInSlot(absolute) == null;
        if (mode == 1 && button == 0 && !empty) stocking.pe$clearItemMarker(absolute);
        else if (mode == 1) stocking.pe$cycleSlotCode(absolute);
        else if (button == 0 && held != null && held.stackSize > 0) stocking.pe$declareItem(absolute, held);
    }

    /**
     * Whether the role this window belongs to is still switched on; always true for the pattern window. A detached row
     * (roles 40 and 41, see {@code MTEHatchProjectEBase#pe$detached}) never enters a GT list, so its registered bit is
     * only ever written by the player's own switch and is not the question here - support is, exactly as
     * {@link PEGTHatchGuiHandler#pe$mayOpen} answers it.
     */
    private boolean pe$familyRoleOn() {
        final HatchRole role = pe$familyRole();
        if (host == null) return false;
        if (host.pe$detached(role)) return host.pe$supportsRole(role) && host.pe$roleEnabled(role);
        return host.pe$isRegistered(role) && host.pe$roleEnabled(role);
    }

    /** The role behind this window's family; the two BloodMagic groups are the detached pair. */
    private HatchRole pe$familyRole() {
        switch (family) {
            case FAMILY_MANUAL:
                return HatchRole.MANUAL_INPUT_4X4;
            case FAMILY_STOCKING:
                return HatchRole.DUAL_INPUT_ME;
            case FAMILY_MAINTENANCE:
                return HatchRole.MAINTENANCE;
            case FAMILY_BLOOD_INPUT:
                // 同族两种端口各属不同的行：门禁问的是这一页真正在读的那个端口所属的行。
                return starInput == null ? HatchRole.ALTAR_OVERCLOCK_RED_MATTER : HatchRole.STAR_CRUSHING_PAN_GALACTIC;
            case FAMILY_BLOOD_PATTERN:
                return HatchRole.AMONK_HEART_PAN_GALACTIC;
            case FAMILY_DAISY_FIELD:
                return HatchRole.PURE_DAISY_FIELD;
            case FAMILY_VIOLENT_MOON:
                return HatchRole.VIOLENT_MOON;
            case FAMILY_ENDOFLAME_PORTS:
                // One row, two ports: whichever page is on screen, the gate is role 45's own.
                return HatchRole.ENDOFLAME_ARRAY_RED;
            case FAMILY_ALCHEMY_CHAMBERS:
                // 一族两行：门禁问的是这一页真正在读的那一个仓所属的行（端口记着它被建给哪一行）。
                return chamberRole == null ? HatchRole.SAGE_ALCHEMY_RED : chamberRole;
            case FAMILY_GAIA_NIGHTMARE:
                return HatchRole.GAIA_NIGHTMARE;
            case FAMILY_BIOVAT:
                // 一族两行，但一个方块只带一行：门禁问的是端口记的那一行（生物圈或天国计划）。
                return bioVat == null ? HatchRole.HEAVEN_PLAN_PAN : bioVat.role();
            case FAMILY_ARCANE_CHAMBERS:
                // 这一族只有一行（52）：页与端口都属于它，门禁问的就是这一行的开关。
                return HatchRole.AURA_CORE_ARCANE;
            case FAMILY_CRUCIBLE_CHAMBERS:
                // 同上，一族一行（53）。
                return HatchRole.AURA_CORE_CRUCIBLE;
            case FAMILY_INFUSION_CHAMBERS:
                // 一族一行（54）：门禁问的就是这一行的开关。少了这一条，页面会闪一下就关（pe$familyRoleOn 落回
                // HatchRole.PATTERN_INPUT，而角色 1 在这块上没有登记）。
                return HatchRole.INFUSION_MATRIX_CELESTIAL;
            case FAMILY_NODE_ANCHOR:
                // 一族一行（55）：门禁问的就是这一行的开关。少了这一条，页面会闪一下就关（pe$familyRoleOn 落回
                // HatchRole.PATTERN_INPUT，而角色 1 在这块上没有登记）。
                return HatchRole.NODE_ANCHOR_CELESTIAL;
            case FAMILY_HEAVENLY_RESEARCH:
                // 一族一行（56），同上。
                return HatchRole.RESEARCH_TABLE_CELESTIAL;
            case FAMILY_BEE:
                // 角色 57/58：门禁问的就是这一块真正支持的那一行（{@link #pe$beeRole()} 已经按支持位归一化过）。
                // 两行都不支持的方块上它答 null，这里<b>退回 PATTERN_INPUT</b>，不把 null 交给 pe$familyRoleOn：
                // 角色 1 在这块上必然没有登记，拒绝因此是明说的、与 54/55/56 少了这一臂时的症状一致；而 null 进
                // pe$isRegistered 只是把同一个问题换成一次查表上的猜（pe$detached 与 pe$isRegistered 都不声明 null）。
                final HatchRole beeRow = pe$beeRole();
                return beeRow == null ? HatchRole.PATTERN_INPUT : beeRow;
            case FAMILY_WIRELESS_SEND_BUS:
                // 一族一行（64）：门禁问的就是这一行的开关。
                return HatchRole.WIRELESS_SEND_BUS;
            case FAMILY_MANUAL_FLUID:
                // 一族一行（65）。
                return HatchRole.MANUAL_FLUID_INPUT;
            case FAMILY_WIRELESS_SEND_HATCH:
                // 一族一行（66）。
                return HatchRole.WIRELESS_SEND_HATCH;
            case FAMILY_MANA_VACUUM:
                return HatchRole.MANA_VACUUM_DARK;
            case FAMILY_CELESTIAL_OVERFLOW:
                return HatchRole.CELESTIAL_MANA_OVERFLOW;
            default:
                return HatchRole.PATTERN_INPUT;
        }
    }

    @Override
    public void onContainerClosed(EntityPlayer player) {
        super.onContainerClosed(player);
        // Whichever port this window wrote through is the one that has to go back to disk; a port this window does not
        // use is null and needs nothing.
        if (pattern != null) pattern.markDirty();
        if (manual != null) manual.markDirty();
        if (stocking != null) stocking.markDirty();
        if (bloodInput != null) bloodInput.markDirty();
        if (starInput != null) starInput.markDirty();
        if (bloodPattern != null) bloodPattern.markDirty();
        if (daisy != null) daisy.markDirty();
        if (violentMoon != null) violentMoon.markDirty();
        if (fuelPort != null) fuelPort.markDirty();
        if (cellPort != null) cellPort.markDirty();
        if (alchemy != null) alchemy.markDirty();
        if (arcane != null) arcane.markDirty();
        if (crucible != null) crucible.markDirty();
        if (gaia != null) gaia.markDirty();
        if (infusion != null) infusion.markDirty();
        if (nodeAnchor != null) nodeAnchor.markDirty();
        if (heavenly != null) heavenly.markDirty();
    }

    /**
     * Shift-click: content to the player inventory, and a player stack into the content slots of the page on screen
     * only. Vanilla's own merge skips destination slots that already hold something, which is why the second direction
     * walks the slots by hand - the same fix {@code PagedContainer:143-152} makes for its page.
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (!canInteractWith(player) || index < 0 || index >= inventorySlots.size()) return null;
        final Slot slot = (Slot) inventorySlots.get(index);
        if (slot == null) return null;
        // Role 3's slots are ghosts and move in neither direction: out would be an item minted from a declaration, in would
        // be a whole stack parked in a slot that may only ever hold one type. Vanilla's own Shift branch asks canTakeStack
        // first; this is the belt for the merge loop and for any caller that reaches here directly.
        if (slot instanceof ContentSlot && ((ContentSlot) slot).kind() == KIND_STOCKING) return null;
        if (!slot.getHasStack()) return null;
        final ItemStack stack = slot.getStack();
        final ItemStack original = stack.copy();
        if (index < contentSlots) {
            // 页内容 → 背包（既有行为，一格不变）。
            if (!mergeItemStack(stack, contentSlots, inventorySlots.size(), true)) return null;
        } else {
            // 背包 → 页内容（既有行为，一格不变）。
            boolean moved = false;
            for (int i = 0; i < contentSlots && stack.stackSize > 0; i++) {
                final Slot target = (Slot) inventorySlots.get(i);
                if (target.isItemValid(stack)) moved |= mergeItemStack(stack, i, i + 1, false);
            }
            if (!moved || stack.stackSize == original.stackSize) return null;
        }
        if (stack.stackSize == 0) slot.putStack(null);
        else slot.onSlotChanged();
        slot.onPickupFromSlot(player, stack);
        return original;
    }

    /** One content slot: its port index follows the page, so the slot list itself is the same on both sides forever. */
    public final class ContentSlot extends Slot {

        private final int kind;
        private final int local;

        private ContentSlot(int kind, int local, IInventory inventory) {
            // The port of this page is the inventory, but the index handed to the constructor is only the slot's place
            // inside its page: every read and write goes through the absolute index the page addresses (getSlotIndex,
            // getStack). A page whose port does not exist yet is built over the empty inventory, so it can never touch
            // another page's slots.
            super(inventory, local, OFFSCREEN, OFFSCREEN);
            this.kind = kind;
            this.local = local;
        }

        /** Which page this slot belongs to, see {@code KIND_*}. */
        public int kind() {
            return kind;
        }

        /** The slot's place inside its own page. */
        public int local() {
            return local;
        }

        /** The port slot it addresses now, or -1 while the page is not shown. */
        public int pe$absolute() {
            return absoluteOf(kind, local);
        }

        public boolean pe$isActive() {
            return slotActive(kind, local);
        }

        @Override
        public int getSlotIndex() {
            return absoluteOf(kind, local);
        }

        /**
         * The stack of the port slot this page addresses, read through the same index as
         * {@link #getSlotIndex()}: the index handed to the {@link Slot} constructor is the slot's place inside its own
         * page, which only equals the port index on the pattern page. A parked slot outside that page has nothing to
         * read, the same reason {@code PagedContainer:53} guards its own read.
         */
        @Override
        public ItemStack getStack() {
            final int absolute = absoluteOf(kind, local);
            return absolute < 0 ? null : inventoryOf(kind).getStackInSlot(absolute);
        }

        /**
         * The pattern page takes encoded patterns and nothing else, through the port's own gate (port:334); the
         * not-consumed slots take everything but a pattern, so a pattern is only ever installed where GT looks for one.
         * This gates the player only: the AE2 push and the port's own writes go straight through
         * {@code setInventorySlotContents} and never ask a slot (port:551-556).
         *
         * <p>Role 2 is an ordinary slot in both directions - the manual region <em>is</em> the player's material - and its page
         * is closed by {@link #canInteractWith} once the role is switched off, so an off role never accepts a stack through
         * here. <b>Role 3 answers {@code false} in both directions</b>: its slots hold ghosts, and every vanilla path that
         * would write a stack into one ({@code slotClick}'s place and swap branches, {@code mergeItemStack}'s fill step) or
         * take one out has to be shut here as well as in {@link #slotClick}. The declaration itself does not need this gate -
         * it is installed by the click handler through the port's own method, never by vanilla's placement.</p>
         */
        @Override
        public boolean isItemValid(ItemStack stack) {
            if (!slotActive(kind, local)) return false;
            if (kind == KIND_PATTERNS) return pattern != null && pattern.pe$acceptsPattern(stack);
            // 角色 41 是样板组：只收编码样板，判据与角色 1 的端口同一条（pe$acceptsPattern）。
            if (kind == KIND_BLOOD_PATTERN) {
                return bloodPattern != null && stack != null && stack.stackSize > 0
                    && stack.getItem() instanceof ICraftingPatternItem;
            }
            // 角色 51：0 号格是机器槽、1..27 是这台机器的样板区；判据问的是它背后那个端口槽，
            // 照端口自己的两条门（见 pe$violentMoonAccepts）。
            if (kind == KIND_VIOLENT_MOON) return pe$violentMoonAccepts(absoluteOf(kind, local), stack);
            // 角色 47/48 是幽灵样板区：只收编码样板，判据就是端口自己那条 setInventorySlotContents 门。
            if (kind == KIND_ALCHEMY_PATTERNS) {
                return alchemy != null && stack != null && stack.stackSize > 0
                    && stack.getItem() instanceof ICraftingPatternItem;
            }
            // 角色 49 是真物品：0 号只收卡塔纳、1..9 只收那两种锭——照端口自己的 pe$accepts 抄一遍，一格都不放宽
            // （端口仍是唯一写入方，这里只挡住 vanilla 的放入与合并路径）。
            if (kind == KIND_GAIA_NIGHTMARE) return gaia != null && gaia.pe$accepts(local, stack);
            // 角色 61/62：0 号放射材料格收任何物品（放错要能放进去、也要能原物取回，行的回答是"没 sievert"而不是
            // "不让你放"）；1..4 幽灵皿格在这条路上**一律不收**——幽灵格靠"记录一份副本"填，从不靠搬运，答 false 才是
            // 玩家手上那枚培养皿不会被 vanilla 拿走的原因。它们的门是记录路径上的 PeBioVatDish。
            if (kind == KIND_BIOVAT_PAGE) return bioVat != null && bioVat.pe$accepts(local, stack);
            // 角色 52/53（神秘时代两个核心）：判据就是端口自己那条 pe$accepts——工作台格只收工作台、动力格只收本档的
            // 法杖或缸中节点、坩埚格只收坩埚、样板格只收编码样板。这一层不是保险而是<b>唯一</b>那道门：端口在
            // setInventorySlotContents 里只能静默 return（它拿不回已经被取走的物品），所以答 false 才是"点击根本不发生"，
            // 物品停在玩家手上。absoluteOf 先把本页位置换成端口槽号，所以翻到哪一页问的都是那一页的槽。
            if (kind == KIND_ARCANE_PAGE) {
                final int absolute = absoluteOf(kind, local);
                return arcane != null && absolute >= 0 && arcane.pe$accepts(absolute, stack);
            }
            if (kind == KIND_CRUCIBLE_PAGE) {
                final int absolute = absoluteOf(kind, local);
                return crucible != null && absolute >= 0 && crucible.pe$accepts(absolute, stack);
            }
            // 角色 54 同一条规则：结构格只收它自己那件结构物（矩阵 / 奥术石 / 奥术石砖），两个吸收槽只收基座与
            // 稳定物，样板格只收编码样板——判据就是端口自己的 pe$accepts，这一层是放行前唯一的门。
            if (kind == KIND_INFUSION_PAGE) {
                final int absolute = absoluteOf(kind, local);
                return infusion != null && absolute >= 0 && infusion.pe$accepts(absolute, stack);
            }
            // 角色 55：判据是端口自己的接收规则（一个什么都能吃、只把源质留下的销毁槽）。
            if (kind == KIND_NODE_ANCHOR) {
                final int absolute = absoluteOf(kind, local);
                return nodeAnchor != null && absolute >= 0 && nodeAnchor.pe$accepts(absolute, stack);
            }
            // 角色 56：判据是端口自己的接收规则（研究笔记）。
            if (kind == KIND_HEAVENLY_RESEARCH) {
                final int absolute = absoluteOf(kind, local);
                return heavenly != null && absolute >= 0 && heavenly.pe$accepts(absolute, stack);
            }
            // 角色 57/58 的十格 / 九格是真物品，但收蜂的只有蜂格：C（{@link #BEE_SLOT_OUTPUT}）是输出，端口自己写，
            // 整格拒收；红物质那一行的 D 槽收的是突变条件要的那个方块物品，整格放行；其余（两条载体槽、A/B 与两列
            // 蜂格）只收蜂，判据就是端口自己那条 {@code PeBeeLink.pe$isBee}——少了这一臂，玩家能在蜂格里码一叠石头，
            // 要等他按下按钮才被告知不是蜂。absoluteOf 先问 slotActive，端口不在或本页不亮时答 -1：
            // 不在的端口于是答 false，不会走到下面去问它任何东西。
            if (kind == KIND_BEE_PAGE) {
                final int absolute = absoluteOf(kind, local);
                if (absolute < 0) return false;
                if (absolute == BEE_SLOT_OUTPUT) return false;
                if (absolute == bee.pe$dSlot()) return true;
                return PeBeeLink.pe$isBee(stack);
            }
            // 波次 25：角色 64 的 121 格是真物品（端口自己就是那个库存），一格都不筛，与角色 2/40/50 同一条。
            if (kind == KIND_WIRELESS_SEND_BUS) return sendBus != null;
            // 两个流体族的格子<b>一律拒收</b>：内容在罐里，物品进格子没有去处，而空的 EMPTY 库存会把放进来的
            // 那一叠直接吞掉（ContentSlot#putStack 写进 EMPTY 就是丢）。答案 false 才是"点击根本不发生、物品留在手上"。
            if (kind == KIND_MANUAL_FLUID || kind == KIND_WIRELESS_SEND_HATCH) return false;
            if (kind == KIND_SHARED || kind == KIND_PER_PATTERN) {
                // 共享电路格只收集成电路，与 GT 自己的电路格同一条谓词（GTUtility.isAnyIntegratedCircuit：GT 的
                // ItemList.Circuit_Integrated 且 damage 0..24）。之前这里答"收任何物品"，于是玩家可以把任意一堆
                // 东西放进一个对全部样板生效的位置上。
                if (kind == KIND_SHARED && local >= SHARED_SLOTS) {
                    return pattern != null && GTUtility.isAnyIntegratedCircuit(stack);
                }
                return pattern != null && !pattern.pe$acceptsPattern(stack);
            }
            // 角色 61/62：幽灵皿格在这一层同样拒收（原生放置/合并都不许进），放射材料格照旧收任何物品——它的判据是
            // 端口自己的 pe$accepts，而"放错了也能退回去"是那一行的语义。
            if (kind == KIND_BIOVAT_PAGE) {
                return bioVat != null && !PeBioVatSlots.isDish(bioVat.role(), local);
            }
            return kind != KIND_STOCKING;
        }

        /**
         * <b>Ghost gate 4 of 4</b> (the other three are in {@link MTEHatchStockingInputPort}): vanilla's Shift click asks this
         * before it hands anything over, and a marker that answered {@code true} would be moved into the player's inventory
         * by {@code transferStackInSlot} - one real item out of a declaration. The other three families keep vanilla's
         * answer.
         */
        @Override
        public boolean canTakeStack(EntityPlayer who) {
            if (kind == KIND_STOCKING) return false;
            // 幽灵皿格同理：Shift 点击若答 true，原生会把"记下来的那份副本"当成真物品搬进背包。放射材料格是真物品，
            // 照旧走原生的答案。
            if (kind == KIND_BIOVAT_PAGE && bioVat != null && PeBioVatSlots.isDish(bioVat.role(), local)) return false;
            return super.canTakeStack(who);
        }

        /**
         * Writes go through {@link MTEHatchPatternInputPort#setInventorySlotContents} (port:424) so the port drops the
         * cached pattern details and flags the network sync; the client half of {@code S2FPacketSetSlot} lands here too,
         * which is why this must never filter - {@link #isItemValid} is the gate. Roles 2 and 3 write through their own
         * port, which is why the inventory is asked and not a field.
         */
        @Override
        public void putStack(ItemStack stack) {
            final int absolute = absoluteOf(kind, local);
            if (absolute < 0) return;
            if (kind == KIND_STOCKING) stack = pe$asMarker(stack);
            // 角色 61/62 的皿格：写入一律经端口的声明口（只留一份 size=1 的副本，培养皿的 NBT 原样保留）。这里不需要
            // 存储族那条"把多出来的还给玩家"的带子，因为端口从不存超过一件，原生物品也就从未离开过玩家。
            if (kind == KIND_BIOVAT_PAGE && bioVat != null && PeBioVatSlots.isDish(bioVat.role(), local)) {
                bioVat.pe$declareDish(absolute, stack);
                onSlotChanged();
                return;
            }
            inventoryOf(kind).setInventorySlotContents(absolute, stack);
            onSlotChanged();
        }

        /**
         * Role 3's slots are <b>declarations</b> - "this block may feed that type" - so a write is reduced to one sample and
         * the rest is handed back to the player carrying the window. The port's own limit
         * ({@code MTEHatchStockingInputPort#getInventoryStackLimit}) already keeps vanilla's placement and merge paths to a
         * single item; this is the belt for a writer that ignores it, and it returns the remainder instead of dropping it -
         * losing 63 items to one click would be far worse than any bookkeeping this page does.
         */
        private ItemStack pe$asMarker(ItemStack stack) {
            if (stack == null || stack.stackSize <= 1) return stack;
            if (!(player instanceof EntityPlayerMP)) return stack;
            final ItemStack excess = stack.copy();
            excess.stackSize = stack.stackSize - 1;
            if (!player.inventory.addItemStackToInventory(excess)) {
                player.dropPlayerItemWithRandomChoice(excess, false);
            }
            final ItemStack marker = stack.copy();
            marker.stackSize = 1;
            return marker;
        }

        /**
         * Taking items goes through the same setter, so a pattern leaving a slot invalidates its cached details. Role 3's slots
         * answer {@code null}: a marker is a ghost, and this is the method the plain left click of {@code Container.slotClick}
         * uses to put the slot's content on the cursor - the shortest of all the paths that would otherwise mint an item out
         * of a declaration.
         */
        @Override
        public ItemStack decrStackSize(int amount) {
            if (kind == KIND_STOCKING) return null;
            // 幽灵皿格：同一个理由（标记不是物品）。这是原生"把槽里的东西放到光标上"的最近一条路。
            if (kind == KIND_BIOVAT_PAGE && bioVat != null && PeBioVatSlots.isDish(bioVat.role(), local)) return null;
            final int absolute = absoluteOf(kind, local);
            if (absolute < 0) return null;
            final IInventory inventory = inventoryOf(kind);
            final ItemStack there = inventory.getStackInSlot(absolute);
            if (there == null || there.stackSize <= 0) return null;
            final ItemStack taken = there.splitStack(Math.min(amount, there.stackSize));
            inventory.setInventorySlotContents(absolute, there.stackSize <= 0 ? null : there);
            return taken;
        }

    }
}
