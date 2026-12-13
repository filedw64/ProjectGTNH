package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import moze_intel.projecte.PECore;
import moze_intel.projecte.utils.Constants;

/**
 * The hatch containers' slice of {@link moze_intel.projecte.utils.GuiHandler}, shaped like
 * {@link moze_intel.projecte.integration.ae2.AEGuiHandler} so the mod wide handler only has to defer:
 * {@link #handles(int)} answers first, then {@link #server} or {@link #client}.
 *
 * <p><b>Fifteen ids, one container.</b> Every page of the line is a {@link PEGTHatchPatternContainer} - it already owns the
 * fixed slot table, the computed slot index and the progress bar page state - and the id only picks the <i>family</i> of
 * pages the window shows: role 1 (patterns, {@link Constants#PEGT_PATTERN_GUI}), role 2 (manual input,
 * {@link Constants#PEGT_MANUAL_GUI}), role 3 (stocking input, {@link Constants#PEGT_STOCKING_GUI}), role 8
 * (maintenance, {@link Constants#PEGT_MAINTENANCE_GUI}), the three BloodMagic groups of the detached rows: role 40's
 * 64 slot item group ({@link Constants#PEGT_BLOOD_INPUT_GUI}), role 41's 256 encoded patterns
 * ({@link Constants#PEGT_BLOOD_PATTERN_GUI}) and {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}'s 64 slot offering bus
 * ({@link Constants#PEGT_STAR_INPUT_GUI}), {@link HatchRole#PURE_DAISY_FIELD}'s 64 slot material group
 * ({@link Constants#PEGT_DAISY_GUI}), and the mana trio's three ids - rows 44 and 46 have no page to show and are
 * refused by {@link #pe$mayOpen}, row 45's two ports are pages of one window ({@link Constants#PEGT_ENDOFLAME_GUI}, see
 * the paragraph below). The same id reaches both halves, so the server and the client build the same slot list for the
 * same window - which is what a click packet needs.</p>
 *
 * <p><b>角色 15's gas chamber is the one exception: a container of its own.</b> Its page carries a single vanilla
 * {@link net.minecraft.inventory.Slot} bound to the block's own {@link PeDimensionMarkerSlot}, plus read-only readouts,
 * and nothing from the pattern container's slot table - so it is {@link PEGTHatchGasChamberContainer} /
 * {@link PEGTHatchGasChamberGui} under {@link Constants#PEGT_GAS_CHAMBER_GUI}, with its family constant living next to
 * them. The two halves below special-case that id before the family lookup; every other id still goes through the
 * pattern container as before.</p>
 *
 * <p><b>The star bus shares the blood input family, but not its id.</b> Its page is the same plain 64 slot grid, so it
 * reuses {@code PEGTHatchPatternContainer.FAMILY_BLOOD_INPUT} and only the block decides which of the two ports that family
 * reads ({@link #pe$starRow}). The <i>id</i> cannot be shared: {@link #roleOf(int)} answers the role a window belongs to,
 * and the two rows are gated on different roles - which is exactly what the panel's page button and
 * {@link #pe$mayOpen} ask.</p>
 *
 * <p><b>The daisy field is the same shape but a family of its own.</b> Its page is that same plain 64 slot grid, yet it
 * cannot join {@code FAMILY_BLOOD_INPUT}: that family resolves its port by <i>support</i>, and each of the three blocks
 * carrying {@link HatchRole#PURE_DAISY_FIELD} carries one of the two rows above as well, so a third port inside it would
 * have no unambiguous owner for either page. One family, one port, and the id still cannot be shared for the reason in
 * the paragraph above.</p>
 *
 * <p><b>Rows 47-49 are two families and three ids.</b> The two alchemy chambers - 47 on the red matter block, 48 on the
 * celestial one - share {@code FAMILY_ALCHEMY_CHAMBERS} and differ only by id: both read the block's <b>one</b> alchemy
 * port, and it is the block that decides whether that port carries one 3x9 ghost pattern area or two
 * ({@code MTEHatchAlchemyPatternPort}). The two ids still have to be two, because {@link #roleOf(int)} and
 * {@link #pe$mayOpen} answer a <i>role</i>, and the two rows are switched on separately. The nightmare (role 49) is a
 * family of its own: its page is ten <b>real</b> item slots - the katar slot and the nine inputs - which no other
 * family's table has, and the pan-galactic block carries role 50 as well, whose family resolves its port by support.
 *
 * <p><b>The violent moon row (role 51) is a family of its own for the same reason, only sharper.</b> Its page is N machine
 * slots followed by one 3x9 encoded pattern area per machine, which no other family's slot table has; and the pan-galactic
 * block carries role 41 <i>as well</i> ({@code MTEHatchPanGalactic}:156,161), so putting its port inside
 * {@code PEGTHatchPatternContainer.FAMILY_BLOOD_PATTERN} - which resolves its port by support - would give that family two
 * owners and the wrong inventory on that one block. One family, one port.</p>
 *
 * <p><b>The mana trio (roles 44-46) follows the same split in a sharper form.</b> All three rows get an id, because the
 * handler answers a role the same way everywhere, but only role 45 has slots: it owns <i>two</i> 64 slot material ports
 * (fuel and the dandelifeon cells), and they share one id and one family because the open request a client may send
 * carries a role and not a port - a second id for the same role would leave its page unreachable
 * ({@code PEGTHatchNetwork.requestOpenPage}). The page axis separates them, which is the mechanism this container already
 * has: page 0 is the fuel port only while that port exists - a block that has not materialised it shows the cell port
 * there instead - page 1 the cell port, and {@code PEGTHatchPatternContainer#stepPage} moves the kind with the page
 * exactly as it does for the two pattern lists. Rows 44 and 46 have no material port at all, so there is nothing
 * for {@link #pe$mayOpen} to test beyond the registry/switch pair: it passes, and the window that opens is empty because
 * those two families hold no slots. The player never asks for it - those two rows' panes are their interface, with the
 * status line and, on row 44, the two counts - but the gate states "openable", not "broken".</p>
 *
 * <p>Both halves resolve the container from the tile, never from the packet: the block at those coordinates has to carry
 * a {@link MTEHatchProjectEBase} whose port for that role exists and is switched on, or nothing opens. That is also why
 * the client half builds the very same container - it is the object the window id is bound to on this side
 * ({@code GuiHandler.getClientGuiElement} is what Forge's open-window packet calls).</p>
 */
public final class PEGTHatchGuiHandler {

    /** Eight blocks, the same reach every window of the hatch uses ({@code PEGTHatchNetwork.PE_MAX_DISTANCE_SQ}). */
    private static final double PE_MAX_DISTANCE_SQ = 64.0D;

    /**
     * 角色 64 的窗口 id：无线发送总线的 121 格物品缓存（{@link PEGTHatchPatternContainer#KIND_WIRELESS_SEND_BUS}）。
     * 一族、一行、一个 id，与角色 50/55/56 同一形状。
     *
     * <p><b>为什么这三个 id 写在这里而不在 {@code utils.Constants}。</b>那一个类按屏幕 id 分册，但这些 id 的唯一读者是本
     * 处理器自己的 {@link #handles(int)} / {@link #familyOf(int)} / {@link #roleOf(int)} / {@link #guiIdOf(HatchRole)}，
     * 而本轮的任务边界只开这个文件。编号仍接着那边最后一个（{@code PEGT_OIL_FIELD_GUI = 0x4719}），冲突由编号本身
     * 避免：三个 id 必须互不相同、也不得撞上 {@code utils.Constants} 里已有的任何一个。</p>
     */
    public static final int PE_GUI_WIRELESS_SEND_BUS = 0x471A;
    /** 角色 65 的窗口 id：人工输入仓的 25 个流体罐。 */
    public static final int PE_GUI_MANUAL_FLUID = 0x471B;
    /** 角色 66 的窗口 id：人工发送仓的 25 个流体罐（与 65 同一张格子的另一行）。 */
    public static final int PE_GUI_WIRELESS_SEND_HATCH = 0x471C;

    /**
     * {@code HatchRole#NYAR_TOUCH_NET}'s window id: the whitelist page of one frequency
     * ({@link PEGTHatchNyarFilterContainer}). One id and not one per frequency, because the frequency is read from the
     * block that opens the page and never from the id - the page belongs to a group the block names, so the block is the
     * only thing that has to travel. Numbered after the last id above and below
     * {@code Constants#PEGT_WIRELESS_FILTER_GUI} ({@code 0x4720}, which the filter pages occupy), so no existing id moves.
     */
    public static final int PE_GUI_NYAR_FILTER = 0x471D;

    private PEGTHatchGuiHandler() {}

    /** True for every id this handler answers, so the mod wide handler can defer to it. */
    public static boolean handles(int id) {
        return id == Constants.PEGT_PATTERN_GUI || id == Constants.PEGT_MANUAL_GUI
            || id == Constants.PEGT_STOCKING_GUI
            || id == Constants.PEGT_MAINTENANCE_GUI
            || id == Constants.PEGT_BLOOD_INPUT_GUI
            || id == Constants.PEGT_BLOOD_PATTERN_GUI
            || id == Constants.PEGT_STAR_INPUT_GUI
            || id == Constants.PEGT_DAISY_GUI
            || id == Constants.PEGT_VIOLENT_MOON_GUI
            || id == Constants.PEGT_MANA_VACUUM_GUI
            || id == Constants.PEGT_ENDOFLAME_GUI
            || id == Constants.PEGT_CELESTIAL_GUI
            || id == Constants.PEGT_ALCHEMY_RED_GUI
            || id == Constants.PEGT_ALCHEMY_CELESTIAL_GUI
            || id == Constants.PEGT_GAIA_GUI
            || id == Constants.PEGT_ARCANE_GUI
            || id == Constants.PEGT_CRUCIBLE_GUI
            || id == Constants.PEGT_INFUSION_GUI
            // 角色 55/56：一格一页，两个 id 各自一族。
            || id == Constants.PEGT_NODE_ANCHOR_GUI
            || id == Constants.PEGT_RESEARCH_GUI
            // 角色 57/58：两个蜂巢仓共用一个 id（{@link #roleOf(int)} 说明为什么能共用）。
            || id == Constants.PEGT_BEE_GUI
            // 角色 61/62：细菌培养缸两行共用一个 id（一个方块只带一行，见 PEGTHatchPatternContainer#FAMILY_BIOVAT）。
            || id == Constants.PEGT_BIOVAT_GUI
            // 角色 15：集气仓页面，<b>独立的容器与 GUI</b>（不是 PEGTHatchPatternContainer 的一族），见
            // PEGTHatchGasChamberContainer。
            || id == Constants.PEGT_GAS_CHAMBER_GUI
            // 角色 63：地下油田页面，与集气仓同一条形状——独立容器与 GUI（PEGTHatchOilFieldContainer/Gui），三档一个 id。
            || id == Constants.PEGT_OIL_FIELD_GUI
            // 波次 25 的三行：64 的 121 格缓存、65 与 66 各 25 个流体罐，三族都在 PEGTHatchPatternContainer 里。
            || id == PE_GUI_WIRELESS_SEND_BUS
            || id == PE_GUI_MANUAL_FLUID
            || id == PE_GUI_WIRELESS_SEND_HATCH
            // 角色 NYAR_TOUCH_NET：频率白名单页（独立容器 + GUI，按频率全局共享的那一份筛选区）。
            || id == PE_GUI_NYAR_FILTER
            // 波次 26：角色 64/66 的<b>目标筛选页</b>，一个目标一个 id（{@code 0x4720 + 目标下标 0..8}）。见 pe$isFilterPage。
            || pe$isFilterPage(id);
    }

    /**
     * 这个 id 是不是角色 64/66 的<b>目标筛选页</b>：{@code Constants.PEGT_WIRELESS_FILTER_GUI + 目标下标}。
     *
     * <p><b>为什么一个目标一个 id。</b>筛选区挂在<b>发送方</b>（{@code MTEHatchProjectEBase#pe$wirelessFilter(int)}）上，
     * 而窗口是 {@code openGui} 用方块坐标开的、id 是它唯一的自由参数——"编辑的是哪一个目标"只能靠 id 带过去。于是服务端
     * 与客户端从同一个数就知道自己在编辑哪一个目标，两边构建出同一份槽位表，点击包也就不会错位。</p>
     */
    public static boolean pe$isFilterPage(int id) {
        return id >= Constants.PEGT_WIRELESS_FILTER_GUI
            && id < Constants.PEGT_WIRELESS_FILTER_GUI + Constants.PEGT_WIRELESS_FILTER_GUI_COUNT;
    }

    /**
     * 这一页能不能开：本块带着角色 64 或 66，并且这个下标上<b>真的有一个目标</b>。
     *
     * <p>与其它页的 {@link #pe$mayOpen} 不同，这里<b>不问注册位、不问开关</b>：筛选区是方块的 NBT（
     * {@code pe$wirelessFilter}），它的唯一作用是决定"这一型发不发"，而一个目标绑上之后玩家第一件事就是给它标记——那
     * 时候这一行可能还没被任何结构检查写入注册位。问注册位等于把唯一的入口关掉。目标本身存在，就是这一页的全部前提。</p>
     */
    /**
     * 客户端那一半的门禁：只问"这个方块带不带 64/66 这一对行"。目标下标不在这一侧复核，理由见
     * {@link #client(int, EntityPlayer, World, int, int, int)} 里那一句——服务端已经问过 {@link #pe$mayOpenFilter}，
     * 而客户端手里那份绑定 NBT 可能比服务端旧。
     */
    public static boolean pe$mayOpenFilterClient(MTEHatchProjectEBase host) {
        return host != null && (host.pe$supportsRole(HatchRole.WIRELESS_SEND_BUS)
            || host.pe$supportsRole(HatchRole.WIRELESS_SEND_HATCH));
    }

    public static boolean pe$mayOpenFilter(MTEHatchProjectEBase host, int target) {
        if (host == null) return false;
        if (target < 0 || target >= MTEHatchProjectEBase.PE_WIRELESS_MAX_TARGETS) return false;
        if (target >= host.pe$wirelessTargetCount()) return false;
        return host.pe$supportsRole(HatchRole.WIRELESS_SEND_BUS) || host.pe$supportsRole(HatchRole.WIRELESS_SEND_HATCH);
    }

    /**
     * {@code NYAR_TOUCH_NET}'s whitelist page may open when this block carries the row <b>and</b> sits on a frequency.
     *
     * <p>The frequency is the page's identity - the filter area it edits is shared by every block on that frequency
     * ({@link PeNyarNet#pe$pool(int)}), not owned by this one - so with no frequency there is nothing to edit and the row's
     * field is where the player has to go first. The route is checked here on the server, where the block's NBT is
     * authoritative; the client half below asks only for the row, because its copy of that NBT can be one packet older
     * than the window and re-asking would turn "the server opened a page" into "the client built none".</p>
     */
    public static boolean pe$mayOpenNyar(MTEHatchProjectEBase host) {
        if (host == null || !host.pe$supportsRole(HatchRole.NYAR_TOUCH_NET)) return false;
        return host.pe$nyarFreq() >= PeNyarNet.PE_MIN_FREQ;
    }

    /** Which page family a window id opens; every id this handler answers maps to exactly one. */
    public static int familyOf(int id) {
        if (id == Constants.PEGT_MANUAL_GUI) return PEGTHatchPatternContainer.FAMILY_MANUAL;
        if (id == Constants.PEGT_STOCKING_GUI) return PEGTHatchPatternContainer.FAMILY_STOCKING;
        if (id == Constants.PEGT_MAINTENANCE_GUI) return PEGTHatchPatternContainer.FAMILY_MAINTENANCE;
        // 碎星祭品总线与红物质那 64 格是同一页形状（同一族），端口由方块支持哪一行决定，见 pe$starRow。
        if (id == Constants.PEGT_BLOOD_INPUT_GUI || id == Constants.PEGT_STAR_INPUT_GUI) {
            return PEGTHatchPatternContainer.FAMILY_BLOOD_INPUT;
        }
        if (id == Constants.PEGT_BLOOD_PATTERN_GUI) return PEGTHatchPatternContainer.FAMILY_BLOOD_PATTERN;
        // 白雏菊田的 64 格与上面两组同形状，但端口不同、方块也可能同时带着上面两行，所以是独立一族。
        if (id == Constants.PEGT_DAISY_GUI) return PEGTHatchPatternContainer.FAMILY_DAISY_FIELD;
        // 角色 51 自带一族：天界档同时带着角色 41，而那一族按“方块支持哪一行”选端口，同一页里放不下第二个端口。
        if (id == Constants.PEGT_VIOLENT_MOON_GUI) return PEGTHatchPatternContainer.FAMILY_VIOLENT_MOON;
        // 角色 44/46 各有自己的族，两族都没有格子：窗口能开（pe$mayOpen 只问注册位与开关），开出来是空的。
        if (id == Constants.PEGT_MANA_VACUUM_GUI) return PEGTHatchPatternContainer.FAMILY_MANA_VACUUM;
        if (id == Constants.PEGT_CELESTIAL_GUI) return PEGTHatchPatternContainer.FAMILY_CELESTIAL_OVERFLOW;
        // 角色 45 那族的两个端口靠“页”分开（第 0 页燃料、第 1 页启命英格子），因为打开请求只带角色号，不带端口。
        if (id == Constants.PEGT_ENDOFLAME_GUI) return PEGTHatchPatternContainer.FAMILY_ENDOFLAME_PORTS;
        // 行 47/48 的两个仓读的是方块自己的那一个样板端口（区数由方块决定），所以一族两个 id；开哪一个由角色定。
        if (id == Constants.PEGT_ALCHEMY_RED_GUI || id == Constants.PEGT_ALCHEMY_CELESTIAL_GUI) {
            return PEGTHatchPatternContainer.FAMILY_ALCHEMY_CHAMBERS;
        }
        // 行 49 是十格真物品（0 号卡塔纳槽 + 九格输入区），没有别的族是这张槽表，所以独立一族。
        if (id == Constants.PEGT_GAIA_GUI) return PEGTHatchPatternContainer.FAMILY_GAIA_NIGHTMARE;
        // 角色 61/62 一族一个端口（五个格：1 真持有 + 4 幽灵），一族两行但一个方块只带一行，所以不需要按 id 分角色。
        if (id == Constants.PEGT_BIOVAT_GUI) return PEGTHatchPatternContainer.FAMILY_BIOVAT;
        // 两个神秘时代核心各一族、各一个端口（一区一页，页轴是区而不是端口），所以两族都不需要按 id 分角色。
        if (id == Constants.PEGT_ARCANE_GUI) return PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS;
        if (id == Constants.PEGT_CRUCIBLE_GUI) return PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS;
        // 注魔矩阵（54）同样一族一个端口、一个 id：5 页是同一个端口里那 135 格样板区的窗口，不是五个端口。
        if (id == Constants.PEGT_INFUSION_GUI) return PEGTHatchPatternContainer.FAMILY_INFUSION_CHAMBERS;
        // 角色 55/56 各一族一个 id：一族一行一个端口，所以不需要像炼金仓那样按 id 分角色。
        if (id == Constants.PEGT_NODE_ANCHOR_GUI) return PEGTHatchPatternContainer.FAMILY_NODE_ANCHOR;
        if (id == Constants.PEGT_RESEARCH_GUI) return PEGTHatchPatternContainer.FAMILY_HEAVENLY_RESEARCH;
        // 角色 57/58 一族一个 id：一个方块只带其中一行，页由方块的支持位分出十格还是九格（见容器的 pe$beeRole）。
        if (id == Constants.PEGT_BEE_GUI) return PEGTHatchPatternContainer.FAMILY_BEE;
        // 角色 15 的集气仓页面不是 {@link PEGTHatchPatternContainer} 的一族：它是独立的一对容器 + GUI，族号写在那边。
        if (id == Constants.PEGT_GAS_CHAMBER_GUI) return PEGTHatchGasChamberContainer.FAMILY_GAS_CHAMBER;
        // 角色 63 与集气仓同一条：那一族不驻在 PEGTHatchPatternContainer 里，族号由本页自己的容器回答。
        if (id == Constants.PEGT_OIL_FIELD_GUI) return PEGTHatchOilFieldContainer.FAMILY_OIL_FIELD;
        // 波次 26：目标筛选页是独立的一对容器 + GUI，族号写在它自己的容器里（与集气仓/地下油田同一条形状）。
        if (pe$isFilterPage(id)) return PEGTHatchWirelessFilterContainer.FAMILY_WIRELESS_FILTER;
        // 波次 25：一族一个 id、一行一个 id，所以这三条不需要像蜂巢那样按角色归一化。
        if (id == PE_GUI_WIRELESS_SEND_BUS) return PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_BUS;
        if (id == PE_GUI_MANUAL_FLUID) return PEGTHatchPatternContainer.FAMILY_MANUAL_FLUID;
        if (id == PE_GUI_WIRELESS_SEND_HATCH) return PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_HATCH;
        // NYAR_TOUCH_NET 的白名单页是独立的一对容器 + GUI，族号写在它自己的容器里（与集气仓/筛选页同一条形状）。
        if (id == PE_GUI_NYAR_FILTER) return PEGTHatchNyarFilterContainer.FAMILY_NYAR_FILTER;
        return PEGTHatchPatternContainer.FAMILY_PATTERN;
    }

    /** The role a window id belongs to, or null for an id this handler does not answer. */
    public static HatchRole roleOf(int id) {
        if (!handles(id)) return null;
        // 共享一个族的几个 id 必须按 id 分角色：族只说明页形状，角色才是开关与门禁。
        if (id == Constants.PEGT_STAR_INPUT_GUI) return HatchRole.STAR_CRUSHING_PAN_GALACTIC;
        // 两个炼金仓同族，只有 id 知道问的是红物质那一行还是天界那一行（两个 id 都在上面那个 handles(id) 之内）。
        if (id == Constants.PEGT_ALCHEMY_RED_GUI) return HatchRole.SAGE_ALCHEMY_RED;
        if (id == Constants.PEGT_ALCHEMY_CELESTIAL_GUI) return HatchRole.SOLAR_TRANSMUTE_CELESTIAL;
        // 蜂巢那一族一族两行，而"打开页面"的请求只带角色号、不带 id：两条角色各有自己的角色号，所以 id 才能是一个
        // （{@code PEGTHatchNetwork#requestOpenPage}）。这里答红物质那一行——<b>它只是门禁要问的那一行的默认值</b>，
        // {@link #pe$mayOpen} 对两条蜂巢行问的是同一个问题（本块支持的那一行 + 开关 + 端口），所以天界那一行照样能开。
        if (id == Constants.PEGT_BEE_GUI) return HatchRole.BEE_EDEN_RED;
        // 角色 15 的集气仓页面：它不经过下面那张按"族"分角色的表（那一族不住在 PEGTHatchPatternContainer 里），
        // 所以 id 在这里直接答它的角色。门禁与开窗都只认这一个答案（{@link #pe$mayOpen} 与 {@link #guiIdOf}）。
        if (id == Constants.PEGT_GAS_CHAMBER_GUI) return HatchRole.AIR_INTAKE;
        // 角色 63：一个 id 三档（只看方块带着哪一档），所以这里答的就是那唯一的一行。
        if (id == Constants.PEGT_OIL_FIELD_GUI) return HatchRole.OIL_FIELD_GUARD;
        // 波次 26：筛选页属于 64/66 这一对行，而这两行一个方块都带着（暗物质仓室），页里的门禁是"这个下标上有目标"
        // （pe$mayOpenFilter），不是角色开关；答 64 是那一对的第一个，与 pe$mayOpenFilter 问的两行并不冲突。
        if (pe$isFilterPage(id)) return HatchRole.WIRELESS_SEND_BUS;
        // NYAR_TOUCH_NET 的白名单页只属于那一行：一族一个 id、一行一个 id，所以这一句就是完整答案。
        if (id == PE_GUI_NYAR_FILTER) return HatchRole.NYAR_TOUCH_NET;
        switch (familyOf(id)) {
            // 波次 25 的三族一族一行，族就足以答出角色。
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_BUS:
                return HatchRole.WIRELESS_SEND_BUS;
            case PEGTHatchPatternContainer.FAMILY_MANUAL_FLUID:
                return HatchRole.MANUAL_FLUID_INPUT;
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_HATCH:
                return HatchRole.WIRELESS_SEND_HATCH;
            case PEGTHatchPatternContainer.FAMILY_MANUAL:
                return HatchRole.MANUAL_INPUT_4X4;
            case PEGTHatchPatternContainer.FAMILY_STOCKING:
                return HatchRole.DUAL_INPUT_ME;
            case PEGTHatchPatternContainer.FAMILY_MAINTENANCE:
                return HatchRole.MAINTENANCE;
            case PEGTHatchPatternContainer.FAMILY_BLOOD_INPUT:
                return HatchRole.ALTAR_OVERCLOCK_RED_MATTER;
            case PEGTHatchPatternContainer.FAMILY_BLOOD_PATTERN:
                return HatchRole.AMONK_HEART_PAN_GALACTIC;
            case PEGTHatchPatternContainer.FAMILY_DAISY_FIELD:
                return HatchRole.PURE_DAISY_FIELD;
            case PEGTHatchPatternContainer.FAMILY_VIOLENT_MOON:
                return HatchRole.VIOLENT_MOON;
            case PEGTHatchPatternContainer.FAMILY_MANA_VACUUM:
                return HatchRole.MANA_VACUUM_DARK;
            case PEGTHatchPatternContainer.FAMILY_ENDOFLAME_PORTS:
                return HatchRole.ENDOFLAME_ARRAY_RED;
            case PEGTHatchPatternContainer.FAMILY_CELESTIAL_OVERFLOW:
                return HatchRole.CELESTIAL_MANA_OVERFLOW;
            // 炼金仓那一族的两个 id 都在上面按 id 提前返回了（族不知道问的是 47 还是 48），所以这里没有它的分支。
            case PEGTHatchPatternContainer.FAMILY_GAIA_NIGHTMARE:
                return HatchRole.GAIA_NIGHTMARE;
            case PEGTHatchPatternContainer.FAMILY_BIOVAT:
                // 一族两行，而这里没有方块可问（roleOf 只拿得到 id）：答红物质那一条当<b>门禁的默认值</b>，与蜂巢那一族
                // 同一条规矩——{@link #pe$mayOpen} 对两条行问的是同一个问题（本块携带的那一行 + 开关 + 端口），所以
                // 天界那一行照样能开页，页自己再用 {@code PEGTHatchPatternContainer#pe$bioVatRole()} 问端口要真行。
                return HatchRole.BIOSPHERE_RED;
            case PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS:
                return HatchRole.AURA_CORE_ARCANE;
            case PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS:
                return HatchRole.AURA_CORE_CRUCIBLE;
            case PEGTHatchPatternContainer.FAMILY_INFUSION_CHAMBERS:
                // 一族一行（54）：页与端口都属于它，门禁问的就是这一行的开关。
                return HatchRole.INFUSION_MATRIX_CELESTIAL;
            case PEGTHatchPatternContainer.FAMILY_NODE_ANCHOR:
                return HatchRole.NODE_ANCHOR_CELESTIAL;
            case PEGTHatchPatternContainer.FAMILY_HEAVENLY_RESEARCH:
                return HatchRole.RESEARCH_TABLE_CELESTIAL;
            default:
                return HatchRole.PATTERN_INPUT;
        }
    }

    /** The window id of a role's page, or -1 for a role that has no page of its own. */
    public static int guiIdOf(HatchRole role) {
        if (role == null) return -1;
        switch (role) {
            case PATTERN_INPUT:
                return Constants.PEGT_PATTERN_GUI;
            case MANUAL_INPUT_4X4:
                return Constants.PEGT_MANUAL_GUI;
            case DUAL_INPUT_ME:
                return Constants.PEGT_STOCKING_GUI;
            case MAINTENANCE:
                return Constants.PEGT_MAINTENANCE_GUI;
            case ALTAR_OVERCLOCK_RED_MATTER:
                return Constants.PEGT_BLOOD_INPUT_GUI;
            case AMONK_HEART_PAN_GALACTIC:
                return Constants.PEGT_BLOOD_PATTERN_GUI;
            case STAR_CRUSHING_PAN_GALACTIC:
                return Constants.PEGT_STAR_INPUT_GUI;
            case PURE_DAISY_FIELD:
                return Constants.PEGT_DAISY_GUI;
            case VIOLENT_MOON:
                return Constants.PEGT_VIOLENT_MOON_GUI;
            case MANA_VACUUM_DARK:
                return Constants.PEGT_MANA_VACUUM_GUI;
            case ENDOFLAME_ARRAY_RED:
                return Constants.PEGT_ENDOFLAME_GUI;
            case CELESTIAL_MANA_OVERFLOW:
                return Constants.PEGT_CELESTIAL_GUI;
            case SAGE_ALCHEMY_RED:
                return Constants.PEGT_ALCHEMY_RED_GUI;
            case SOLAR_TRANSMUTE_CELESTIAL:
                return Constants.PEGT_ALCHEMY_CELESTIAL_GUI;
            case GAIA_NIGHTMARE:
                return Constants.PEGT_GAIA_GUI;
            // 角色 61/62：两行共用一个页面 id——页里的格子由方块携带的那一行决定（见 familyOf）。
            case BIOSPHERE_RED:
            case HEAVEN_PLAN_PAN:
                return Constants.PEGT_BIOVAT_GUI;
            case AURA_CORE_ARCANE:
                return Constants.PEGT_ARCANE_GUI;
            case AURA_CORE_CRUCIBLE:
                return Constants.PEGT_CRUCIBLE_GUI;
            case INFUSION_MATRIX_CELESTIAL:
                return Constants.PEGT_INFUSION_GUI;
            case NODE_ANCHOR_CELESTIAL:
                return Constants.PEGT_NODE_ANCHOR_GUI;
            case RESEARCH_TABLE_CELESTIAL:
                return Constants.PEGT_RESEARCH_GUI;
            case BEE_EDEN_RED:
            case BEE_PARADISE_PAN:
                // 两行一个 id：页的槽数是方块的支持位决定的，不是 id 决定的（见 {@link #roleOf(int)} 的说明）。
                return Constants.PEGT_BEE_GUI;
            case AIR_INTAKE:
                // 角色 15：集气仓页面（独立容器，见 PEGTHatchGasChamberContainer）。这一行不是"从角色面板请求某一页"
                // 的常规入口——它的按钮走 {@code PE_OP_OPEN_GAS_CHAMBER}——但把 id 答出来让 roleOf/guiIdOf 这一对
                // 在"角色 15 的页面是哪一个"这个问题上只有一个答案，门禁也因此可以按同一张表写。
                return Constants.PEGT_GAS_CHAMBER_GUI;
            case OIL_FIELD_GUARD:
                // 角色 63：三档共用一个 id，页里的名字/耗材/范围由方块那一档决定。
                return Constants.PEGT_OIL_FIELD_GUI;
            // 波次 25 的三行：一族一个 id，所以面板上那颗「打开页面」走的就是通用那条请求
            // （PEGTHatchNetwork#requestOpenPage 只带角色号，服务端由 pe$openRole 解析成这里的 id）。
            case WIRELESS_SEND_BUS:
                return PE_GUI_WIRELESS_SEND_BUS;
            case MANUAL_FLUID_INPUT:
                return PE_GUI_MANUAL_FLUID;
            case WIRELESS_SEND_HATCH:
                return PE_GUI_WIRELESS_SEND_HATCH;
            case NYAR_TOUCH_NET:
                // NYAR_TOUCH_NET 的白名单页：面板上那颗按钮走通用请求（只带角色号），服务端由 pe$openRole 解析成这个 id，
                // 页里的频率再问方块要（pe$nyarFreq），所以 id 不需要携带频率。
                return PE_GUI_NYAR_FILTER;
            default:
                return -1;
        }
    }

    public static Object server(int id, EntityPlayer player, World world, int x, int y, int z) {
        final MTEHatchProjectEBase host = host(world, x, y, z);
        if (host == null) return null;
        // 角色 15 的集气仓页面：它有自己的容器（一个真 Slot + 只读读数台），门禁是 {@link #pe$mayOpen} 对
        // {@link HatchRole#AIR_INTAKE} 的答案。**样板窗口的放宽已经撤掉**：那一格不再住在样板窗口里，所以这里不再有
        // "带标记格就允许角色 1 关着开窗"的第二入口，样板窗口回到只认 {@code PATTERN_INPUT} 的原来形状。
        if (id == Constants.PEGT_GAS_CHAMBER_GUI) {
            if (!pe$mayOpen(host, HatchRole.AIR_INTAKE)) return null;
            return new PEGTHatchGasChamberContainer(player, host, x, y, z);
        }
        // 角色 63 的地下油田页面：同样是"一个真槽位 + 只读读数"，门禁问的是本块支不支持这一行（方块单摆也能开，
        // 因为那一格是方块自己的，与 GT 的注册位无关，见 pe$mayOpen）。
        if (id == Constants.PEGT_OIL_FIELD_GUI) {
            if (!pe$mayOpen(host, HatchRole.OIL_FIELD_GUARD)) return null;
            return new PEGTHatchOilFieldContainer(player, host, x, y, z);
        }
        // 波次 26：目标筛选页。目标下标就在 id 里，门禁是 pe$mayOpenFilter（这一下标上有目标），两边因此建出同一份槽表。
        if (pe$isFilterPage(id)) {
            final int target = id - Constants.PEGT_WIRELESS_FILTER_GUI;
            if (!pe$mayOpenFilter(host, target)) return null;
            return new PEGTHatchWirelessFilterContainer(player, host, x, y, z, target);
        }
        // NYAR_TOUCH_NET 的频率白名单页：独立的一对容器 + GUI，门禁是"带这一行且已有频率"（pe$mayOpenNyar）。
        if (id == PE_GUI_NYAR_FILTER) {
            if (!pe$mayOpenNyar(host)) return null;
            return new PEGTHatchNyarFilterContainer(player, host, x, y, z);
        }
        if (!pe$mayOpen(host, roleOf(id))) return null;
        return new PEGTHatchPatternContainer(player, host, familyOf(id), x, y, z);
    }

    /**
     * The client half builds the same container, but tolerates a port the tile has not materialised yet: the role mask
     * reaches a client through the tile's description packet, and the open window must not depend on which packet
     * arrived first. The creating getters are the same lazy creation the NBT load uses.
     */
    @SideOnly(Side.CLIENT)
    public static Object client(int id, EntityPlayer player, World world, int x, int y, int z) {
        final MTEHatchProjectEBase host = host(world, x, y, z);
        if (host == null || !handles(id)) return null;
        // 角色 15 的集气仓页面：客户端建同一对容器 + GUI，不建任何端口（这一页读的是方块自己的读数，存量走进度条）。
        if (id == Constants.PEGT_GAS_CHAMBER_GUI) {
            return new PEGTHatchGasChamberGui(new PEGTHatchGasChamberContainer(player, host, x, y, z));
        }
        if (id == Constants.PEGT_OIL_FIELD_GUI) {
            return new PEGTHatchOilFieldGui(new PEGTHatchOilFieldContainer(player, host, x, y, z));
        }
        if (pe$isFilterPage(id)) {
            // 客户端<b>不</b>查"这个下标上有没有目标"：那一份答案来自方块的存档 NBT，而绑定是在最后一次区块下发之后
            // 才写上的，客户端手里的 {@code pe$wirelessTargetCount()} 可能是旧的。服务端已经把门禁问过一遍了（能开窗就
            // 说明那个目标在），客户端再问一次只会让"服务器开了窗、客户端却建不出容器"变成一扇永远打不开的窗口。
            if (!pe$mayOpenFilterClient(host)) return null;
            final int target = id - Constants.PEGT_WIRELESS_FILTER_GUI;
            // 装了 NEI 才有"从物品面板直接拖进九格"这一条：安装入口自身不碰任何 NEI 类型，且只装一次；NEI 缺席时它提前
            // 返回，这一页与没有这个功能时逐字相同（拖拽仍然只能靠光标里真的拿着东西）。
            PeNeiFilterDropHook.pe$ensure();
            return new PEGTHatchWirelessFilterGui(new PEGTHatchWirelessFilterContainer(player, host, x, y, z, target));
        }
        // NYAR_TOUCH_NET 的白名单页：客户端建同一对容器 + GUI。频率不在这一侧复核，理由与上面那一页相同——服务端已经
        // 问过 pe$mayOpenNyar，而客户端手里那份 NBT 可能更旧；页里的频率由 NyarPanelMessage 的答案填上。
        if (id == PE_GUI_NYAR_FILTER) {
            if (host == null || !host.pe$supportsRole(HatchRole.NYAR_TOUCH_NET)) return null;
            return new PEGTHatchNyarFilterGui(new PEGTHatchNyarFilterContainer(player, host, x, y, z));
        }
        pe$ensurePort(host, familyOf(id));
        return new PEGTHatchPatternGui(new PEGTHatchPatternContainer(player, host, familyOf(id), x, y, z));
    }

    /**
     * The one server side entry that opens the page of a role other than the pattern bus, called from
     * {@link PEGTHatchNetwork.OpenRequestHandler}. Everything is checked here, in this order: the block at those
     * coordinates (never a packet's numbers), then the role - registered <b>and</b> switched on, with its port
     * functional - and finally the reach.
     *
     * <p>Role 8 is the one page with nothing to switch on in a port: its two parameters are the block's own, so the gate
     * is the role itself.</p>
     *
     * @return whether the window was opened
     */
    public static boolean pe$openRole(EntityPlayerMP player, HatchRole role, int x, int y, int z) {
        if (player == null || role == null) return false;
        final int id = guiIdOf(role);
        if (id < 0) return false;
        final World world = player.worldObj;
        if (world == null) return false;
        final MTEHatchProjectEBase host = host(world, x, y, z);
        // NYAR_TOUCH_NET 的白名单页问的是它自己那条门禁（带这一行 + 已经有频率）：这一行不接 GT 的结构列表，
        // {@link #pe$mayOpen} 的"端口可用"那一条对它没有意义，问下去只会让按钮永远打不开页。
        final boolean mayOpen = role == HatchRole.NYAR_TOUCH_NET ? pe$mayOpenNyar(host) : pe$mayOpen(host, role);
        if (!mayOpen) return false;
        if (player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) > PE_MAX_DISTANCE_SQ) return false;
        // Forge's open: the server builds the container through GuiHandler.getServerGuiElement and the client gets the
        // id, so the window id and both containers come from one place (AEBlock:275 opens its terminals the same way).
        player.openGui(PECore.instance, id, world, x, y, z);
        return true;
    }

    /**
     * Whether that role's page may be opened right now: registered, switched on (which includes the master config switch,
     * see {@link MTEHatchProjectEBase#pe$roleEnabled}) and backed by a functional port. A role the block cannot fill at
     * all fails the first test, so a hand-crafted packet cannot page a block that never had that role.
     *
     * <p>The two detached BloodMagic rows are the exception, and only in that first test: a detached row never enters a GT
     * list ({@link MTEHatchProjectEBase#pe$detached}), so its registered bit is written by nothing but the player's own
     * switch - support plus switch plus port is the whole question there, which {@link #pe$detachedPort} answers. Roles 61
     * and 62 ({@link HatchRole#BIOSPHERE_RED}, {@link HatchRole#HEAVEN_PLAN_PAN}) are exempted from the same test for the
     * same reason: their state is the block's own NBT and the host reads it through {@code PeBioVatModule}, so a block
     * standing on its own with the role switched on must be able to open its page before any structure check ever runs.
     * <b>角色 15 ({@link HatchRole#AIR_INTAKE}) is exempted one step further</b>: its page is the block's own readout plus
     * the block's own dimension-marker slot, so the only question is whether this block carries the row at all - not the
     * switch, not the registered bit, not a port. That is precisely why the marker slot could leave the pattern window:
     * it has a page of its own that opens while the role is off. Every other family still requires the registered bit,
     * which only GregTech's structure check writes.</p>
     */
    public static boolean pe$mayOpen(MTEHatchProjectEBase host, HatchRole role) {
        if (host == null || role == null) return false;
        // <b>先归一，再问任何一条以角色为键的问题。</b>两行蜂巢共用一个窗口 id，而 roleOf(int) 没有方块可问（契约见本类开头），
        // 它对两行都答红物质那一行；不归一的话天界方块会拿一个自己根本没有的角色去问注册位，第一条测试就否掉，那一页永远
        // 开不出来。pe$beeRow 把这两行换成本块真正带着的那一行，别的角色原样返回。
        role = pe$beeRow(host, role);
        if (role == null) return false;
        // 角色 61/62 与蜂巢两行同一条规矩：共用一个窗口 id，而 roleOf(id) 只能答默认值（红物质那一条）。不在这里换成
        // 本块真正带着的那一行，天界方块就会被问"你支持红物质行吗"→ 恒 false → 那一页永远开不出来。
        role = pe$bioVatRow(host, role);
        if (role == null) return false;
        // 分离行（40/41）永远进不了 GT 的列表，它的 registered 位只有玩家自己扳开关时才会写上（见 pe$detached），
        // 所以这里问的是"本块支不支持 + 开关 + 端口"，不是注册位；两个新页面开的就是这两行。
        final HatchPort detachedPort = pe$detachedPort(host, role);
        if (detachedPort != null) {
            return host.pe$supportsRole(role) && host.pe$roleEnabled(role) && detachedPort.functional();
        }
        // <b>角色 61/62 与分离族同构，因此也在这道注册位闸之前。</b>这两行的状态是方块自己的 NBT
        // （{@code NBT_BIOSPHERE_ITEM} / {@code NBT_HEAVEN_CULTURES}），宿主侧经 {@code PeBioVatModule} 读它，跟任何 GT
        // 舱位列表里的槽位无关——所以"方块单摆在地上、角色已开"时这一页就必须能开。注册位的唯一写入方是 GT 的结构检查，
        // 单摆方块恒 {@code false}，把这两行留在下面那道闸之后等于让它们永远走不到（用户实机报的正是这个：只有按钮音效，
        // 页面不弹）。创建型 getter 是必须的：方块可能还没经历过一次结构检查，端口就是这一句建出来的，紧随其后的
        // {@code server(...)} 才建得起容器。
        if (role == HatchRole.BIOSPHERE_RED || role == HatchRole.HEAVEN_PLAN_PAN) {
            return host.pe$supportsRole(role) && host.pe$roleEnabled(role) && host.pe$bioVatPort().functional();
        }
        // <b>角色 15 的集气仓页面走同一条"在注册位闸之前"的规矩，理由更硬。</b>这一页上是方块自己持有的那一格维度
        // 标记（{@code PeDimensionMarkerSlot}）与方块自己的读数（容量/气路/存量），既不占 GT 的舱位槽、也不依赖端口；
        // 而"玩家能把标记放进去"正是这一格从样板窗口搬出来的唯一理由。留在闸后等于：方块单摆在地上、角色还没开时，
        // 玩家连标记都放不进去——换了个窗口，毛病照旧。所以只问本块支不支持这一行。
        if (role == HatchRole.AIR_INTAKE) return host.pe$supportsRole(role);
        // <b>角色 63 走同一条。</b>这一页的全部内容是方块自己持有的那一格耗材（PeOilFieldFuelSlot）与方块自己的读数，
        // 既没有 GT 舱位槽也不依赖端口；而"玩家能先把料放进去"正是这一页存在的理由。留在注册位闸之后等于：方块单摆着、
        // 角色还没开时，连料都放不进去。
        if (role == HatchRole.OIL_FIELD_GUARD) return host.pe$supportsRole(role);
        if (!host.pe$isRegistered(role) || !host.pe$roleEnabled(role)) return false;
        switch (role) {
            case PATTERN_INPUT:
                final MTEHatchPatternInputPort pattern = host.pe$patternPortIfAny();
                return pattern != null && pattern.functional();
            case MANUAL_INPUT_4X4:
                // The creating getter: a player who has just switched the role on may open the page before the machine
                // re-checks its structure, and the port holds nothing but its own slot array until the next attach.
                return host.pe$manualInputPort()
                    .functional();
            case DUAL_INPUT_ME:
                return host.pe$stockingInputPort()
                    .functional();
            case MAINTENANCE:
                // Nothing to switch on in a port here: the two parameters are the block's own (see the class doc).
                return host.pe$supportsRole(role);
            case PURE_DAISY_FIELD:
                // The creating getter, like role 2: a row switched on before the next structure check has its port already
                // laying its slots out, and functional() is the block's own switch on it.
                return host.pe$daisyMaterialPort()
                    .functional();
            case VIOLENT_MOON:
                // Same rule as role 2's and role 50's: the creating getter, so a row switched on a moment ago can be
                // paged before the next structure check, and functional() is the block's own switch on the port.
                return host.pe$violentMoonPort()
                    .functional();
            case ENDOFLAME_ARRAY_RED:
                // Both ports are the page's own, so both have to be there and switched on: the fuel timer and the
                // dandelifeon round read them every tick, and a page over a port the block refuses to work is a window
                // whose slots nothing consumes. Creating getters, on the rule above.
                return host.pe$fuelPort()
                    .functional() && host.pe$cellPort()
                        .functional();
            case SAGE_ALCHEMY_RED:
            case SOLAR_TRANSMUTE_CELESTIAL:
                // 两个仓各自一行，读的却是方块自己的那一个样板端口（区数由方块决定，1 或 2）：创建型 getter，于是"刚
                // 扳开开关、下一次结构检查还没跑"的这一行也能开页，functional() 就是方块对本行的开关。
                return host.pe$alchemyPort()
                    .functional();
            case GAIA_NIGHTMARE:
                // 行 49 的端口就是它的卡塔纳槽与九格输入区：端口在、方块开着，这一页才有可读的格子。
                return host.pe$gaiaPort()
                    .functional();
            case AURA_CORE_ARCANE:
                // 与角色 50/51 同一条规则：创建型 getter，所以"刚扳开开关、下一次结构检查还没跑"的这一行也能开页，
                // functional() 就是方块对本行的开关。
                return host.pe$arcanePort()
                    .functional();
            case AURA_CORE_CRUCIBLE:
                return host.pe$cruciblePort()
                    .functional();
            case INFUSION_MATRIX_CELESTIAL:
                // 与角色 50/51/52 同一条规则：创建型 getter，所以"刚扳开开关、下一次结构检查还没跑"的这一行也能开页，
                // functional() 就是方块对本行的开关。
                return host.pe$infusionPort()
                    .functional();
            case NODE_ANCHOR_CELESTIAL:
                // 角色 55：创建型 getter，与角色 50/51/52/53/54 同一条规则——刚扳开开关、下一次结构检查还没跑的这一行
                // 也能开页，functional() 就是方块对本行的开关（神秘时代在 + 这一行开着）。
                return host.pe$nodeAnchorPort()
                    .functional();
            case RESEARCH_TABLE_CELESTIAL:
                // 角色 56：同一条规则，页就是那个研究台端口的一格研究笔记槽。
                return host.pe$heavenlyPort()
                    .functional();
            // 波次 25 的三行：与角色 50/51/52 同一条规则——创建型 getter，所以"刚扳开开关、下一次结构检查还没跑"的
            // 这一行也能开页，functional() 就是方块对本行的开关。上面那道注册位闸已经问过，所以这里只差端口这一句。
            case WIRELESS_SEND_BUS:
                return host.pe$wirelessSendPort() instanceof MTEHatchWirelessSendPort
                    && ((MTEHatchWirelessSendPort) host.pe$wirelessSendPort()).functional();
            case MANUAL_FLUID_INPUT:
                // Only dark matter has a standalone fluid page. The other tiers expose their tanks through role 2.
                return host.pe$supportsRole(role) && host.pe$manualFluidInputPort() != null
                    && host.pe$manualFluidInputPort().functional();
            case WIRELESS_SEND_HATCH:
                return host.pe$wirelessSendHatchPort() instanceof MTEHatchWirelessSendHatchPort
                    && ((MTEHatchWirelessSendHatchPort) host.pe$wirelessSendHatchPort()).functional();
            case BEE_EDEN_RED:
            case BEE_PARADISE_PAN:
                // 角色 57/58：注册位、开关，以及"方块有的那一个蜂巢仓"是 functional 的——两行共用一个 id，所以这里问的
                // 是<b>本块支持的那一行</b>：手搓一份天界方块的蜂巢请求，{@code host.pe$supportsRole} 会把它挡在门外。
                // 创建型 getter 在这里不适用（{@code pe$beePortIfAny()} 只读、不建），因为端口的建立本来就由注册位驱动
                // （{@code pe$ensurePorts}），而开页的这一刻它若还不在，页上的格子就没有库存可读。
                return host.pe$supportsRole(role) && host.pe$isRegistered(role)
                    && host.pe$beePortIfAny() != null
                    && host.pe$beePortIfAny()
                        .functional();
            case MANA_VACUUM_DARK:
            case CELESTIAL_MANA_OVERFLOW:
                // No port to test, so the registered/enabled pair above is the whole question - the rule role 8 follows.
                // These two rows own no slot page, but this gate must not answer "cannot open" for a row that is
                // registered and switched on: row 44's two counts are filled from its pane and from nowhere else, and a
                // false here is indistinguishable from a broken row. The window such a row opens is empty by
                // construction (those two families' contentCount is 0), and the container answers an empty slot table
                // without ever touching a port, so nothing has to be refused to keep it safe.
                return true;
            default:
                return false;
        }
    }

    /**
     * <b>Turns a window id's role into the row the block actually carries; every other role passes through unchanged.</b>
     *
     * <p>The two bee rows open one id ({@link Constants#PEGT_BEE_GUI}). {@link #roleOf(int)} has no block to ask - its
     * contract is documented at the top of this class - so it answers the red row for both. Every role-keyed question in
     * {@link #pe$mayOpen} (the detached port lookup, the registered/switch pair, the switch arm) would then be asked about
     * a row the pan-galactic block does not have, and the <i>first</i> of them, the registered bit, answers {@code false}
     * before the bee arm is ever reached. Normalizing <b>here, once, and before that first question</b> is what makes the
     * shared id legal: the caller keeps passing {@code roleOf(id)}, and this method decides which row that id names
     * <b>on this block</b>.</p>
     *
     * <p>The pan row is asked first, which is only a preference: a block carries exactly one of the two and never both
     * ({@code MTEHatchRedMatterUltimate} carries 57, {@code MTEHatchPanGalactic} 58). A block that carries neither answers
     * {@code null}, and the caller refuses - a bee window is never opened over a nest that does not exist.</p>
     */
    private static HatchRole pe$beeRow(MTEHatchProjectEBase host, HatchRole role) {
        if (role != HatchRole.BEE_EDEN_RED && role != HatchRole.BEE_PARADISE_PAN) return role;
        if (host.pe$supportsRole(HatchRole.BEE_PARADISE_PAN)) return HatchRole.BEE_PARADISE_PAN;
        return host.pe$supportsRole(HatchRole.BEE_EDEN_RED) ? HatchRole.BEE_EDEN_RED : null;
    }

    /**
     * <b>Roles 61 and 62 share one window id for the same reason the bee pair does, so they need the same normalisation.</b>
     * {@link #roleOf(int)} is handed an id and no block, so it answers {@link HatchRole#BIOSPHERE_RED} for
     * {@code Constants#PEGT_BIOVAT_GUI}; a gate that asked a <i>pan-galactic</i> block whether it supports the <i>red matter</i>
     * row would be answered {@code false} forever and its page would never open - which is exactly what the user reported,
     * after the ordering fix of the previous round had already let the red matter block through.
     *
     * <p><b>Normalised here, once, before any question keyed on the role</b> - the same place and for the same reason as
     * {@link #pe$beeRow}: the callers keep passing {@code roleOf(id)}, and this decides which row that id names <b>on this
     * block</b>. The rule itself is {@link PeBioVatRows#pick(HatchRole, boolean, boolean)}, a pure function, because the
     * mistake that made this necessary was a wrong <em>value</em> and a pure rule can be asserted in a test JVM while this
     * method cannot.</p>
     */
    private static HatchRole pe$bioVatRow(MTEHatchProjectEBase host, HatchRole role) {
        return PeBioVatRows.pick(
            role,
            host.pe$supportsRole(HatchRole.BIOSPHERE_RED),
            host.pe$supportsRole(HatchRole.HEAVEN_PLAN_PAN));
    }

    /**
     * The port behind one of the two detached BloodMagic pages, or {@code null} for every other role. Both ports are
     * created lazily by the block, so asking for one costs what the other creating getters cost - which is why the role
     * switch below is written once, here, and not twice.
     */
    private static HatchPort pe$detachedPort(MTEHatchProjectEBase host, HatchRole role) {
        if (role == HatchRole.ALTAR_OVERCLOCK_RED_MATTER) return host.pe$bloodInputPort();
        if (role == HatchRole.AMONK_HEART_PAN_GALACTIC) return host.pe$bloodPatternPort();
        if (role == HatchRole.STAR_CRUSHING_PAN_GALACTIC) return host.pe$starInputPort();
        return null;
    }

    /**
     * <b>Which of the two 64 slot BloodMagic item groups this block carries</b>: {@code true} for
     * {@link HatchRole#STAR_CRUSHING_PAN_GALACTIC}'s offering bus, {@code false} for
     * {@link HatchRole#ALTAR_OVERCLOCK_RED_MATTER}'s altar input.
     *
     * <p>Asked by <i>support</i> and never by the switch, because both halves of the window - and the client, which reads a
     * description packet that may arrive late - have to resolve the same port object for the same tile. No block of this
     * line carries both rows ({@code MTEHatchRedMatterUltimate} supports the altar row, {@code MTEHatchPanGalactic} the star
     * rows), so support is a complete answer; if a tier ever carried both, the star row wins here and its page would then
     * be the only one of the two reachable, which is the failure this sentence exists to make visible.</p>
     */
    public static boolean pe$starRow(MTEHatchProjectEBase host) {
        return host != null && host.pe$supportsRole(HatchRole.STAR_CRUSHING_PAN_GALACTIC);
    }

    /**
     * 角色 15 的维度标记格那个 1 格库存，<b>本方块没有这一格时答 {@code null}</b>（PLAN §0.3 第 2 条）。
     *
     * <p><b>为什么这个读数要放在这里。</b>集气仓页面的那一半（{@link PEGTHatchGasChamberContainer} 注册 {@code Slot}、
     * {@link PEGTHatchGasChamberGui} 画井与标签）必须问同一个答案，而"哪一档方块带这一格"是<b>方块</b>的属性，不是
     * 页的属性：三档里只有泛银河覆写 {@code pe$dimensionMarkerSupported()}。这一页之外只有面板印它的名字，两侧
     * 各写一次 {@code block == ...} 的判定就会漂——这个类已经因为同样的理由收着
     * {@link #pe$starRow(MTEHatchProjectEBase)}。</p>
     *
     * <p>返回对象而不是下标：标记不在 {@code mInventory} 里，所以没有"第几格"可答——那个 1 格库存自己就是那一格，
     * 下标恒为 {@link PeDimensionMarkerSlot#PE_INDEX}。{@code null} 是"没有这一格"，调用方只需判一次：暗/红两档
     * 打开同一页面时这一格不注册，页面其余只读读数照常显示。</p>
     */
    public static PeDimensionMarkerSlot pe$dimensionMarkerInventory(MTEHatchProjectEBase host) {
        return host != null && host.pe$dimensionMarkerSupported() ? host.pe$dimensionMarkerInventory() : null;
    }

    /** Creates the port a family's slot objects read, unless the tile already has one (client half only). */
    @SideOnly(Side.CLIENT)
    private static void pe$ensurePort(MTEHatchProjectEBase host, int family) {
        switch (family) {
            // 波次 25 的三族各一个端口，客户端这一侧照例补建（描述包迟到的那一次也要建，否则第一次开窗是空页）。
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_BUS:
                if (!(host.pe$wirelessSendPort() instanceof MTEHatchWirelessSendPort)) return;
                return;
            case PEGTHatchPatternContainer.FAMILY_MANUAL_FLUID:
                if (host.pe$manualFluidInputPortIfAny() == null) host.pe$manualFluidInputPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_WIRELESS_SEND_HATCH:
                if (!(host.pe$wirelessSendHatchPort() instanceof MTEHatchWirelessSendHatchPort)) return;
                return;
            case PEGTHatchPatternContainer.FAMILY_MANUAL:
                if (host.pe$manualInputPortIfAny() == null) host.pe$manualInputPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_STOCKING:
                if (host.pe$stockingInputPortIfAny() == null) host.pe$stockingInputPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_MAINTENANCE:
                // Role 8 has no port to read: its page is the block's own two parameters, so nothing is allocated here.
                return;
            case PEGTHatchPatternContainer.FAMILY_BLOOD_INPUT:
                // 同一族两种端口：块支持碎星那一条就建祭品总线，否则建祭坛输入。两边问的是同一个判据，所以建的是同一个对象。
                if (pe$starRow(host)) {
                    if (host.pe$starInputPortIfAny() == null) host.pe$starInputPort();
                    return;
                }
                if (host.pe$bloodInputPortIfAny() == null) host.pe$bloodInputPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_BLOOD_PATTERN:
                if (host.pe$bloodPatternPortIfAny() == null) host.pe$bloodPatternPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_DAISY_FIELD:
                if (host.pe$daisyMaterialPortIfAny() == null) host.pe$daisyMaterialPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_VIOLENT_MOON:
                if (host.pe$violentMoonPortIfAny() == null) host.pe$violentMoonPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_ENDOFLAME_PORTS:
                // 两页两个端口，所以两个都建：第 0 页读燃料仓，第 1 页读启命英格子仓。
                if (host.pe$fuelPortIfAny() == null) host.pe$fuelPort();
                if (host.pe$cellPortIfAny() == null) host.pe$cellPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_ALCHEMY_CHAMBERS:
                // 一族一个端口（区数由方块决定），所以这里不分红物质/天界：客户端的页与面板读的是同一个对象。
                if (host.pe$alchemyPortIfAny() == null) host.pe$alchemyPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_GAIA_NIGHTMARE:
                if (host.pe$gaiaPortIfAny() == null) host.pe$gaiaPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_BIOVAT:
                // 一族一个端口（五个格），两行共用：页与面板读的是同一个对象。
                if (host.pe$bioVatPortIfAny() == null) host.pe$bioVatPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_ARCANE_CHAMBERS:
                // 一族一个端口（区数由方块决定），客户端的页与面板读的是同一个对象。
                if (host.pe$arcanePortIfAny() == null) host.pe$arcanePort();
                return;
            case PEGTHatchPatternContainer.FAMILY_CRUCIBLE_CHAMBERS:
                if (host.pe$cruciblePortIfAny() == null) host.pe$cruciblePort();
                return;
            case PEGTHatchPatternContainer.FAMILY_INFUSION_CHAMBERS:
                // 一族一个端口：结构区与 5 页样板都读它，客户端的页与面板因此是同一个对象。
                if (host.pe$infusionPortIfAny() == null) host.pe$infusionPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_NODE_ANCHOR:
                // 一族一个端口：客户端的页与那个方块读的是同一个对象。
                if (host.pe$nodeAnchorPortIfAny() == null) host.pe$nodeAnchorPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_HEAVENLY_RESEARCH:
                if (host.pe$heavenlyPortIfAny() == null) host.pe$heavenlyPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_BEE:
                // 一族一个端口：方块支持天界那一行就建失乐园的仓，否则建伊甸园那一个（与容器解析的是同一个判据）。
                if (host.pe$supportsRole(HatchRole.BEE_PARADISE_PAN)) {
                    if (host.pe$paradisePortIfAny() == null) host.pe$paradisePort();
                    return;
                }
                if (host.pe$edenPortIfAny() == null) host.pe$edenPort();
                return;
            case PEGTHatchPatternContainer.FAMILY_MANA_VACUUM:
            case PEGTHatchPatternContainer.FAMILY_CELESTIAL_OVERFLOW:
                // 这两行没有端口，所以这里没有东西要建：窗口就算开出来也一格内容槽都没有。
                return;
            case PEGTHatchPatternContainer.FAMILY_PATTERN:
            default:
                // 角色 1 的样板端口：客户端这一侧照旧补建（描述包迟到的那一次也要建，否则第一次开窗是空页）。C2 曾
                // 在这里加过"角色 1 关着就不建"的闸，为的是样板窗口被借用成标记格窗口的那个状态；那个借用已经撤掉，
                // 闸也随之撤掉——它让客户端的端口存在与否取决于一个可能晚到的描述包，而两端容器里的 patternCount()
                // 一旦不同，翻页箭头就按 pageCount()==1 被置灰。
                if (host.pe$patternPortIfAny() == null) host.pe$patternPort();
                return;
        }
    }

    /** The block at those coordinates as this mod's hatch, or null when it is not one. */
    static MTEHatchProjectEBase host(World world, int x, int y, int z) {
        if (world == null || !world.blockExists(x, y, z)) return null;
        final TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity)) return null;
        final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
        return mte instanceof MTEHatchProjectEBase ? (MTEHatchProjectEBase) mte : null;
    }
}
