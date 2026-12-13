package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.fluids.FluidStack;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import io.netty.buffer.ByteBuf;
import moze_intel.projecte.utils.PELogger;

/**
 * The two messages of the hatch panel - role operations and the open answer - plus the page requests of the pattern
 * bus container, on their own channel so nothing here touches ProjectE's existing packet handler or its GUI handler.
 *
 * <p>The pattern bus itself is a vanilla container ({@link PEGTHatchPatternContainer}) and syncs its contents and its
 * page through the container channels; only two things need a packet of their own: a page request (the client may ask,
 * the server decides) and the "open the pattern bus" request the role panel's button sends, because a foreign screen
 * cannot call {@code openGui} on the server.</p>
 *
 * <p>The server never trusts the client: a page request names a window id and is answered only while that very
 * container is the player's open one, and an open request names coordinates that must carry a
 * {@link MTEHatchProjectEBase} whose pattern role is registered and switched on, within reach of the player.</p>
 */
public final class PEGTHatchNetwork {

    /** Distance a player may be from the hatch for an operation to count; walking away closes the GUI anyway. */
    private static final double PE_MAX_DISTANCE_SQ = 64.0D;

    /**
     * The channel every message of this file travels on. Package private rather than private so that a message can send
     * itself ({@link PeBatchLineMessage#pe$sendNearby(net.minecraft.world.World)}): the senders of this class are its
     * public static entry points, and a peer class in this package needs the channel without a second static surface.
     */
    static SimpleNetworkWrapper pe$channel;

    /**
     * Server thread hand-off, the shape {@code integration/ae2/AENetwork:20,27-30,43} uses: a network handler runs on
     * the netty thread and must not touch a container that the server tick is reading at the same time.
     *
     * <p>Package private rather than private so that a handler living in its own file - {@link PeNeiGhostDishMessage}'s,
     * the only one that is not a nested class here - queues its work exactly the way the eleven in this file do, instead
     * of growing a second scheduler.</p>
     */
    static final Queue<Runnable> pe$tasks = new ConcurrentLinkedQueue<>();
    private static final TickHandler pe$tick = new TickHandler();

    /**
     * A named public class, not an anonymous one: Forge generates the event invoker with ASM into a different class
     * loader, and an anonymous subclass of {@link Object} is synthetic and package private, so the generated handler
     * failed with {@code IllegalAccessError} when it called {@code tick}. Both the class and the method are public.
     */
    public static final class TickHandler {

        @SubscribeEvent
        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            for (int i = 0; i < 256; i++) {
                final Runnable task = pe$tasks.poll();
                if (task == null) return;
                task.run();
            }
        }
    }

    private PEGTHatchNetwork() {}

    public static void register() {
        if (pe$channel != null) return;
        pe$channel = NetworkRegistry.INSTANCE.newSimpleChannel("projecte:gt_hatch");
        // Every message is registered on both sides, whatever direction it travels in. The Side argument names the side
        // that *handles* the message; it does not scope the codec table, and the side that only sends needs that table
        // too: FMLIndexedMessageToMessageCodec.addDiscriminator fills two maps at once (types: class -> id, read by
        // encode; discriminators: id -> class, read by decode) and SimpleNetworkWrapper shares one codec between both
        // channels, so a side that sends a message it never registered stamps the map's no-entry value in place of the
        // discriminator. 1 and 4 therefore carry Side.CLIENT on a dedicated server too (AENetwork:23-24).
        pe$channel.registerMessage(RoleHandler.class, RoleMessage.class, 0, Side.SERVER); // C -> S: role op
        pe$channel.registerMessage(OpenHandler.class, OpenMessage.class, 1, Side.CLIENT); // S -> C: panel data
        pe$channel.registerMessage(PageHandler.class, PageMessage.class, 2, Side.SERVER); // C -> S: page request
        pe$channel.registerMessage(OpenRequestHandler.class, OpenRequestMessage.class, 3, Side.SERVER); // C -> S: open
        pe$channel.registerMessage(FluidHandler.class, FluidMessage.class, 4, Side.CLIENT); // S -> C: fluid summary
        pe$channel.registerMessage(SetComputationHandler.class, SetComputationMessage.class, 5, Side.SERVER); // C -> S: a
                                                                                                             // typed value
        // C -> S: one row of the role panel's submodule section. A message of its own because a toggle names a second
        // block position next to the chamber, and RoleMessage's single int has no room for one (see SubmoduleMessage).
        pe$channel.registerMessage(SubmoduleHandler.class, SubmoduleMessage.class, 6, Side.SERVER);
        // S -> C: the line of the batch this controller just settled, to the players near that block. A message of its
        // own because it belongs to no window: the panel reads it through generateCurrentProgress, whether the player
        // has anything open or not (see PeBatchLineMessage for why a packet is the only way it reaches the client).
        pe$channel.registerMessage(PeBatchLineMessage.Handler.class, PeBatchLineMessage.class, 7, Side.CLIENT);
        // C -> S: one parameter of roles 31 and 32. A message of its own for the same reason SubcomputationMessage is
        // one: the panel edits five numbers on two rows, and RoleMessage's single int carries an operation and a step,
        // not a field selector next to a typed value (see SetBeamParameterMessage).
        pe$channel.registerMessage(SetBeamParameterHandler.class, SetBeamParameterMessage.class, 8, Side.SERVER);
        // S -> C: the whole display state of one bee nest (roles 57/58). A message of its own because the container's bar
        // channel carries one int per id, and this snapshot is three species UIDs plus six rates - a rate is a long, and a
        // bar would cut it in half (see BeeSnapshot).
        pe$channel.registerMessage(BeeHandler.class, BeeMessage.class, 9, Side.CLIENT);
        // C -> S: one ghost culture dish of role 62, dragged in from NEI. A message of its own because the payload is an
        // ItemStack and none of the eleven above carries one - RoleMessage's single int has no room for a stack, and a
        // dish's identity is the culture in its NBT (BioItemList#getPetriDish), which cannot be encoded into an int at
        // all (see PeNeiGhostDishMessage). The panel reaches it only through the NEI bridge, which is not loaded unless
        // NEI is present.
        pe$channel.registerMessage(PeNeiGhostDishMessage.Handler.class, PeNeiGhostDishMessage.class, 10, Side.SERVER);
        // C -> S: one ghost cell of the target filter page, dragged in from NEI. Its own message for the reason above -
        // the payload is an ItemStack - and its own discriminator rather than the dish message's, because the two carry
        // different bodies (a dish slot versus target + page + cell) and neither may break the other. It exists only
        // behind PeNeiFilterDropHook, which is not loaded unless NEI is present.
        pe$channel.registerMessage(PeNeiFilterDropMessage.Handler.class, PeNeiFilterDropMessage.class, 11, Side.SERVER);
        // C -> S: the frequency of the NYAR_TOUCH_NET row. A message of its own because the value is a typed number the
        // panel owns and because the answer is not the open packet (that one has no field for a frequency) but
        // NyarPanelMessage below (see NyarFreqMessage).
        pe$channel.registerMessage(NyarFreqHandler.class, NyarFreqMessage.class, 12, Side.SERVER);
        // C -> S: one cell / one retention number of the frequency's whitelist page. Its own message for the reason
        // PeNeiFilterDropMessage is one: the payload a cell needs - page, cell, a long retention and an operation - has no
        // room in RoleMessage's single int (see PeNyarFilterMessage).
        pe$channel.registerMessage(PeNyarFilterMessage.Handler.class, PeNyarFilterMessage.class, 13, Side.SERVER);
        // S -> C: the panel data of that row and of its whitelist page - the frequency, the on/off answer, the pool
        // snapshot and (for the page) the nine items, nine fluids and their retentions. Only a server can answer it: the
        // pool and the filter live on the server, so a client mirrors what arrived here and nothing else.
        pe$channel.registerMessage(NyarPanelHandler.class, NyarPanelMessage.class, 14, Side.CLIENT);
        pe$channel.registerMessage(PeNyarStockMessage.Handler.class, PeNyarStockMessage.class, 15, Side.SERVER);
        pe$channel.registerMessage(PeNyarStockMessage.ReplyHandler.class, PeNyarStockMessage.Reply.class, 16, Side.CLIENT);
        pe$channel.registerMessage(PeStockingDropMessage.Handler.class, PeStockingDropMessage.class, 17, Side.SERVER);
        // The queue only has work when a page request arrives, which is a server side event; registering the listener on
        // both sides keeps this in one place and costs one empty poll per client tick.
        FMLCommonHandler.instance()
            .bus()
            .register(pe$tick);
    }

    /** The unit {@link #pe$packWUm} carries the line width in: a tenth of a um, so 100 um travels as 1000. */
    public static final int PE_PCB_W_SCALE = 10;
    /** The widest line width the wire accepts before clamping: 100000 um, far past anything the host's slider offers. */
    public static final int PE_PCB_W_MAX = 1000000;

    /**
     * The host's line width packed for the open packet: {@code round(um * PE_PCB_W_SCALE)}, clamped into
     * {@code [1, PE_PCB_W_MAX]}, and {@code 0} for "there is no host to ask" - the answer the panel draws as
     * {@link PePcbFormula#PE_DEFAULT_W} and names as the default. One int and no floating point on the wire, and the clamp
     * is what keeps a non-finite or absurd width from a hand edited machine out of the panel's arithmetic.
     */
    public static int pe$packWUm(double wUm) {
        if (!(wUm > 0.0) || Double.isInfinite(wUm) || Double.isNaN(wUm)) return 0;
        final double scaled = Math.round(wUm * PE_PCB_W_SCALE);
        if (scaled < 1.0) return 1;
        return scaled > PE_PCB_W_MAX ? PE_PCB_W_MAX : (int) scaled;
    }

    /**
     * The packed width back out, clamped a second time: a receiver that meets a word this side never wrote - an
     * out-of-date sender, a stream that is not this packet - lands on the same range instead of on a width of infinity.
     * {@code 0} answers {@code 0}, which every caller reads as "no host, use the default".
     */
    public static double pe$unpackWUm(int packed) {
        if (packed <= 0) return 0.0;
        final int clamped = packed > PE_PCB_W_MAX ? PE_PCB_W_MAX : packed;
        return clamped / (double) PE_PCB_W_SCALE;
    }

    /**
     * Server to one player: show both role sets of the hatch at these coordinates, plus the mask of the roles this block
     * supports at all - the GUI draws a rail cell and a table row for those only - plus the two ME numbers the ME output
     * pane prints (see {@link MTEHatchProjectEBase#pe$meLinkState()}).
     *
     * <p>The submodule switch travels with them ({@link MTEHatchProjectEBase#pe$childInherit()}): its row is drawn from the
     * answer this packet carries, and every write of the switch re-pushes the packet (see {@link RoleHandler}), so the
     * panel never derives that state locally and never has to guess what the block holds.</p>
     *
     * <p><b>The submodule section travels the same way, and that is why this packet was extended instead of a second
     * server-to-client message being added.</b> A client cannot resolve a controller, so the rows can only come from
     * here; and every write of the exclusion list is answered with a fresh open packet ({@link SubmoduleHandler}), exactly
     * like the switch, so a second request/answer pair would duplicate this one's trigger and could then disagree with it
     * after a click. {@code moduleRows} is empty for a block that sits in no controller or whose controller lists
     * nothing, which is the state the panel draws as "no connected submodules"; {@code childExcludeCount} is how full the
     * list is, so the panel can say when it has reached {@link MTEHatchProjectEBase#PE_CHILD_EXCLUDE_MAX} and a click
     * stops taking effect.</p>
     *
     * <p><b>{@code pcbWUm10} is the one number of the PCB pane the block does not hold.</b> The line width belongs to the
     * controller the block sits in ({@code PePcbHost#pe$wUm}), so the pane cannot derive it; it travels here - in tenths of
     * a um, {@code 0} for "no host to ask" - and the client multiplies it back out with {@link PePcbFormula}. See
     * {@link #pe$packWUm} for the two ends of that number.</p>
     */
    public static void requestOpen(EntityPlayerMP player, int x, int y, int z, long[] registered, long[] active,
        long[] supported, int meState, int meCache, long computation, long debugComputation, int harmonyTime, int harmonyChance,
        boolean childInherit, int childExcludeCount, ModuleRow[] moduleRows, int beamEnergy, int beamFocus,
        boolean beamPhoton, int beamParticle, int beamFrequency, int beamObserverFrequency, int pcbMask,
        int pcbParamsA, int pcbParamsB, int pcbWUm10, int pcbExtra, int atomMultiplier, boolean inputIsolated) {
        if (pe$channel == null || player == null) return;
        final OpenMessage message = new OpenMessage(
                x,
                y,
                z,
                registered,
                active,
                supported,
                meState,
                meCache,
                computation,
                debugComputation,
                harmonyTime,
                harmonyChance,
                childInherit,
                childExcludeCount,
                moduleRows,
                beamEnergy,
                beamFocus,
                beamPhoton,
                beamParticle,
                beamFrequency,
                beamObserverFrequency,
                pcbMask,
                pcbParamsA,
                pcbParamsB,
                pcbWUm10,
                pcbExtra);
        message.atomMultiplier = atomMultiplier;
        message.inputIsolated = inputIsolated;
        pe$channel.sendTo(message, player);
    }

    /**
     * Client to server: one of the role operations on one role of the hatch at these coordinates. {@code value} is only
     * read by {@link MTEHatchProjectEBase#PE_OP_COMPUTATION} (the signed step of role 16's parameter) and is ignored by
     * every other operation, which is why the five-argument overload below stays the one the switches use.
     */
    public static void sendOp(int x, int y, int z, int index, byte op) {
        sendOp(x, y, z, index, op, 0);
    }

    /** The same request with the number {@link MTEHatchProjectEBase#PE_OP_COMPUTATION} carries. */
    public static void sendOp(int x, int y, int z, int index, byte op, int value) {
        if (pe$channel == null) return;
        pe$channel.sendToServer(new RoleMessage(x, y, z, index, op, value));
    }

    /**
     * Client to server: role 18's parameter as the player typed it. The client only turns the text into a number; the range
     * is the block's alone ({@link MTEHatchProjectEBase#pe$setDebugComputation} clamps and refuses), because a second opinion
     * on this side is a second range that can disagree with the stored one.
     */
    public static void sendSecondSelf(int x, int y, int z, String mode) {
        if (pe$channel == null) return;
        final RoleMessage message = new RoleMessage(x, y, z, HatchRole.SECOND_SELF_STACK.ordinal(),
            MTEHatchProjectEBase.PE_OP_SECOND_SELF_SELECT, 0);
        message.mode = mode == null ? "" : mode;
        pe$channel.sendToServer(message);
    }

    public static void sendComputation(int x, int y, int z, int index, long value) {
        if (pe$channel == null) return;
        pe$channel.sendToServer(new SetComputationMessage(x, y, z, index, value));
    }

    /**
     * Client to server: <b>one parameter of role 31 or 32 as the player typed or clicked it</b>.
     *
     * <p>A message of its own and not another {@code RoleMessage} operation, for the reason
     * {@link SetComputationMessage} is one: the emitter's pane edits four parameters and the observer's one, each of them a
     * number that has nothing to do with an operation's signed step, and {@code RoleMessage}'s {@code op} plus single
     * {@code value} pair has room for exactly one of those two dimensions. Here the role index, the field and the value
     * travel together, so the server can refuse a field that does not belong to the row the client named
     * ({@code MTEHatchProjectEBase#pe$setBeamParameter}).</p>
     *
     * <p>The client sends the number it parsed and nothing else: no clamp, no range check, no second opinion
     * ({@code MTEHatchProjectEBase#pe$setBeamEnergy} and its four siblings own the ranges, and the panel is re-pushed with
     * what the block really holds).</p>
     */
    public static void sendBeamParameter(int x, int y, int z, int index, int field, int value) {
        if (pe$channel == null) return;
        pe$channel.sendToServer(new SetBeamParameterMessage(x, y, z, index, field, value));
    }

    // ---------------------------------------------------------------- the pattern bus container

    /** Operation: go back to the paginated pattern list. */
    public static final byte PE_PAGE_PATTERNS = 0;
    /** Operation: one page forward in the pattern list. */
    public static final byte PE_PAGE_PREV = 1;
    /** Operation: one page back in the pattern list. */
    public static final byte PE_PAGE_NEXT = 2;
    /** Operation: the shared 9x9 not-consumed catalogue. */
    public static final byte PE_PAGE_SHARED = 3;
    /** Operation: the nine not-consumed slots of pattern {@code value}. */
    public static final byte PE_PAGE_PER = 4;
    /** Operation: jump to the page holding the first pattern matching {@code text}. */
    public static final byte PE_PAGE_SEARCH = 5;
    /**
     * Operation: leave this container and go back to the role panel of the hatch it belongs to. Every other operation
     * stays inside the container; this one closes it, so the handler answers it before the container sees it.
     */
    public static final byte PE_PAGE_OVERVIEW = 6;
    /**
     * Action: set role 8's time multiplier to {@code value}, in percent. Only the maintenance page of the container answers
     * it, and the range is the block's own (see {@link PEGTHatchPatternContainer#pe$applyRequest}).
     */
    public static final byte PE_PARAM_PERCENT = 7;
    /** Action: set role 8's lock to {@code value} ticks; same page and same rule as {@link #PE_PARAM_PERCENT}. */
    public static final byte PE_PARAM_LOCK_TICKS = 8;
    /**
     * Action: switch role 8's lock on ({@code value != 0}) or off ({@code 0}); the celestial block only, because it is the
     * only tier that carries the lock.
     */
    public static final byte PE_PARAM_LOCK_ONOFF = 9;
    public static final byte PE_STOCK_FLUID_CLICK = 30;
    public static final byte PE_STOCK_ORE_FILTER = 31;
    public static final byte PE_STOCK_AUTO = 40;
    // ---------------------------------------------------------------- roles 64/66: the target filter page (wave 26 D2)

    /**
     * <b>换一页</b>：{@code value} = 0（物品）或 1（流体）。无线发送那条线上的筛选页是
     * {@link PEGTHatchWirelessFilterContainer}，页号住在容器里（服务端权威），所以这一条 op 的落点是<b>玩家正开着的那个
     * 容器</b>，不是方块：九格 {@code Slot} 在两个页面上是同一批下标，页一变，同一个 {@code Slot} 的 {@code getStack()}
     * 就换成另一页那九格，槽位表不动、点击包不会错位。
     *
     * <p>不新开一条通道，也不新开一个包：{@link #sendOp} 的载荷本来就是"方块坐标 + 角色下标 + 一个 op + 一个 int"，
     * 换页与切模式各占一个 op 就够，而 {@link RoleHandler} 已经是这一族请求唯一的服务端落点。</p>
     */
    public static final byte PE_OP_WIRELESS_FILTER_PAGE = 60;
    /**
     * <b>切一个目标的筛选模式</b>：{@code value = 目标下标 << 8 | 通道 << 4 | 模式}（目标 0..8、通道 0 物品 / 1 流体、模式
     * 0 白名单 / 1 黑名单 / 2 不过滤）。三样东西都是小整数，一个 int 装得下，于是"给物品开黑名单而给流体开白名单"这条
     * 要求不需要第二个包——通道就在低 4 位里。
     *
     * <p>服务端只认三态，越界值由 {@code PeWirelessSplit.pe$clampMode} 夹回白名单；目标下标越界一律拒绝（
     * {@link MTEHatchProjectEBase#pe$wirelessTargetCount()}）。</p>
     */
    public static final byte PE_OP_WIRELESS_FILTER_MODE = 61;
    /**
     * <b>标一格</b>：{@code value = 通道 << 4 | 格号}（通道 0 物品 / 1 流体，格号 0..8）。载荷里<b>没有标记内容</b>——服务端
     * 自己取 {@code player.inventory.getItemStack()}，与 role 29「存储输入总成」流体区那条
     * {@code PE_STOCK_FLUID_CLICK} 同一条规矩：客户端只发"我点了哪一格"，手上有什么由服务端读。
     *
     * <p><b>为什么九格需要一条 op 而不是靠槽位点击。</b>这一页的九格是幽灵格，原版 {@code slotClick} 那条路把"记下这一型"
     * 与"客户端发的点击包"绑在一起，而这一页的页面在 {@code mouseClicked} 里自己命中矩形（不碰 super），所以点击包根本
     * 不存在；手势只剩"发一条 op"这一种表达。落点是
     * {@link PEGTHatchWirelessFilterContainer#pe$applyCell(int, net.minecraft.entity.player.EntityPlayer)}，
     * 与 NEI 拖拽最终落到同一个 {@link PeWirelessFilter#pe$mark(byte, int, net.minecraft.item.ItemStack)}。</p>
     *
     * <p>编号取 62，紧挨着这一族的另两条：{@link RoleMessage}（本页发的就是这个消息）的 op 空间里 60/61 已属这一族，
     * 33..59 与 62 都没有别的 {@code RoleMessage} 分支接过。同号的 {@code PE_BEE_KILL_SIX = 62} 走的是
     * {@link PageMessage}，两个 op 空间由消息类型分流（见 {@link RoleHandler} 的分支顺序），不会互相吃掉。</p>
     */
    public static final byte PE_OP_WIRELESS_FILTER_CELL = 62;
    // ---------------------------------------------------------------- roles 55 and 56

    /**
     * 操作：在角色 55 的类型列表里<b>只选中</b>一种类型（{@code value} = 0..4，{@code PeNodeAnchorCore#PE_TYPES} 的下标），
     * <b>不应用</b>——它只写进容器自己的临时字段，节点一个字节都没动。应用是下面那一条。
     */
    public static final byte PE_NODE_TYPE_SELECT = 41;
    /**
     * 操作：把<b>选中的</b>那种类型交给端口（{@code MTEHatchNodeAnchorPort#pe$setNodeType}）。真正的切换才扣上限，
     * 这一条规则在端口里；容器这一层只复验下标与节点存在。
     */
    public static final byte PE_NODE_TYPE_APPLY = 42;
    /** 操作：角色 55 的“精炼”开关（{@code value != 0} 为开）。 */
    public static final byte PE_NODE_REFINED = 43;
    /** 操作：角色 55 的“充能”开关；状态位，效果等规格。 */
    public static final byte PE_NODE_CHARGED = 44;
    /** 操作：角色 55 的“稳定化”开关，也是“高级稳定化”的前置。 */
    public static final byte PE_NODE_STABILISED = 45;
    /**
     * 操作：角色 55 的“高级稳定化”。服务端用 {@code PeNodeAnchorCore#pe$advancedAllowed} 复核：稳定化没开就不许开，
     * 关掉永远允许。
     */
    public static final byte PE_NODE_STABILISED_ADVANCED = 46;
    /**
     * 操作：角色 55 的“视界半径”。<b>老编号</b>：它来自布尔时代（开/关），今天页上已经没有这个开关——半径是 0..32 的
     * 数值，走下面两条 {@code RADIUS_DOWN}/{@code RADIUS_UP}。保留它只为不重排既有编号：收到 1 表示“回到原生 16”，
     * 收到 0 表示“关掉（0）”，两端都由 {@code PeNodeAnchorCore} 夹紧。
     */
    public static final byte PE_NODE_VIEW_RADIUS = 47;
    /** 操作：角色 55 的视界半径<b>减一</b>；服务端在 {@code PeNodeAnchorCore#pe$radiusStep} 里步进并夹 0..32。 */
    public static final byte PE_NODE_RADIUS_DOWN = 48;
    /** 操作：角色 55 的视界半径<b>加一</b>；与 {@link #PE_NODE_RADIUS_DOWN} 同一条夹紧规则。 */
    public static final byte PE_NODE_RADIUS_UP = 49;

    // ---------------------------------------------------------------- roles 57 and 58: the two bee nests

    /**
     * <b>The fourteen presses of the bee pages, one id each, in the order {@code PEGTHatchPatternContainer.BEE_ACTIONS}
     * lists the port's own actions.</b> One op per action rather than one op with a packed pair: the action's own value
     * already spends its bits on the row and the direction ({@code (row << 3) | direction}, {@code (row << 16) | delta}),
     * and a second packing on top of that is exactly how a "previous allele" step silently becomes row 0.
     *
     * <p>The ids start at 50: 0..9, 30..36 and 40..49 belong to the pages above, and a bee op that aliased one of them
     * would be answered by two different branches of {@code PEGTHatchPatternContainer#pe$applyRequest}.</p>
     */
    public static final byte PE_BEE_PURIFY = 50;
    /** Op: operation 1's confirm - purify the carrier bee in slot 0. */
    public static final byte PE_BEE_MODIFY = 51;
    /** Op: operation 2's confirm - rewrite the carrier bee in slot 1 from the twelve allele pickers. */
    public static final byte PE_BEE_EQUALIZE = 52;
    /** Op: operation 3's confirm - conjure the equalized bee of A and B into C. */
    public static final byte PE_BEE_DUPLICATE = 53;
    /** Op: operation 4 - the bee swarms evolve. */
    public static final byte PE_BEE_SEND = 54;
    /** Op: operation 4's other half - send the bees of 4A/4B into the block's population. */
    public static final byte PE_BEE_TAB = 55;
    /** Op: switch the operation tab under the grid ({@code value} 0..5). */
    public static final byte PE_BEE_CYCLE = 56;
    /** Op: step one six-state selector ({@code value} = {@code (row << 3) | direction}, row 0..12). */
    public static final byte PE_BEE_ALLELE = 57;
    /** Op: step one allele picker ({@code value} = {@code (row << 16) | delta}, delta -1 or +1). */
    public static final byte PE_BEE_BEETYPE = 58;
    /** Op: choose the bee type the next conjured bee gets ({@code value} 0 drone / 1 princess). */
    public static final byte PE_BEE_FREEZE = 59;
    /** Op: pause or resume one population row ({@code value} = species row 0..2). */
    public static final byte PE_BEE_EXTINCT = 60;
    /** Op: destroy one population row - the red nest's half ({@code value} = species row 0..2). */
    public static final byte PE_BEE_MERCY = 61;
    /** Op: release one population row - the pan nest's half ({@code value} = species row 0..2). */
    public static final byte PE_BEE_KILL_SIX = 62;
    /** Op: step the cross-breed's result picker ({@code value} = delta -1 or +1); the pan nest only (D14). */
    public static final byte PE_BEE_CROSS = 63;
    static final byte PE_INPUT_CIRCUIT_STEP = 64;
    static final byte PE_STOCK_ITEM_CLICK = 65;

    /**
     * Asks the server to switch the open pattern bus container; {@code window} is that container's id.
     *
     * <p>A bee press (the {@code PE_BEE_*} ops) travels on this same entry point, through the page's own
     * {@code pe$request}, so the two bee rows deliberately have no wire method of their own: the one that used to sit in
     * this file was never called, and a second public path for the same message is a second path nobody tests.</p>
     */
    static void requestPage(PEGTHatchPatternContainer container, byte op, int value, String text) {
        if (pe$channel == null || !container.pe$inputViewReady()) return;
        pe$channel.sendToServer(new PageMessage(container.windowId, container.pe$inputView(), op, value, text));
    }

    /** Asks the server to open the pattern bus container of the hatch at these coordinates (role panel button). */
    public static void requestOpenPattern(int x, int y, int z) {
        if (pe$channel == null) return;
        pe$channel.sendToServer(new OpenRequestMessage(x, y, z, -1));
    }

    /**
     * Asks the server to open the page of one role of the hatch at these coordinates: role 2 (manual input), 3 (stocking
     * input) and 8 (maintenance) each have a container of their own, and the server answers only while that role is
     * registered <b>and</b> switched on ({@link PEGTHatchGuiHandler#pe$openRole}).
     */
    public static void requestOpenPage(int x, int y, int z, int roleIndex) {
        if (pe$channel == null) return;
        pe$channel.sendToServer(new OpenRequestMessage(x, y, z, roleIndex));
    }

    // ---------------------------------------------------------------- role 3's fluid buffer

    /**
     * Fluid entries one summary carries. The stocking page draws {@link PEGTHatchPatternContainer#FLUID_LINES} rows and
     * counts the rest, so a 144 slot block cannot turn a display into a large packet; the total travels separately.
     */
    public static final int PE_FLUID_ENTRIES_MAX = 32;

    /**
     * Server to one player: the read-only fluid summary of role 3's buffer in the window {@code window}. Only a server can
     * answer this - a client has no buffer of its own, it mirrors what arrived here and nothing else.
     */
    public static void sendStockingFluids(EntityPlayerMP player, int window, int page, String[] names, long[] amounts,
        long[] consumed, int total, String filter, boolean automatic) {
        if (pe$channel == null || player == null) return;
        pe$channel.sendTo(new FluidMessage(window, page, names, amounts, consumed, total, filter, automatic), player);
    }

    public static final class FluidSummary {
        public static final FluidSummary EMPTY = new FluidSummary(new String[0], new long[0], new long[0], 0, "", false);
        private final String[] names;
        private final long[] amounts;
        private final long[] consumed;
        private final int total;
        public final String filter;
        public final boolean automatic;
        FluidSummary(String[] names, long[] amounts, long[] consumed, int total, String filter, boolean automatic) {
            this.filter = filter;
            this.automatic = automatic;
            this.names = names;
            this.amounts = amounts;
            this.consumed = consumed;
            this.total = total;
        }
        public int size() { return names.length; }
        public int total() { return total; }
        public String name(int index) { return index >= 0 && index < names.length ? names[index] : ""; }
        public long amount(int index) { return index >= 0 && index < amounts.length ? amounts[index] : 0L; }
        public long consumed(int index) { return index >= 0 && index < consumed.length ? consumed[index] : 0L; }
    }

    public static final class FluidMessage implements IMessage {
        private int window;
        private int page;
        private int total;
        private String filter = "";
        private boolean automatic;
        private String[] names = new String[0];
        private long[] amounts = new long[0];
        private long[] consumed = new long[0];
        public FluidMessage() {}
        FluidMessage(int window, int page, String[] names, long[] amounts, long[] consumed, int total, String filter, boolean automatic) {
            this.filter = filter;
            this.automatic = automatic;
            this.window = window;
            this.page = page;
            this.names = names;
            this.amounts = amounts;
            this.consumed = consumed;
            this.total = total;
        }
        @Override
        public void fromBytes(ByteBuf buf) {
            window = buf.readInt();
            page = buf.readInt();
            total = buf.readInt();
            filter = ByteBufUtils.readUTF8String(buf);
            if (filter.length() > 128) throw new IllegalArgumentException("Ore filter too long");
            automatic = buf.readBoolean();
            final int count = buf.readInt();
            if (count < 0 || count > PEGTHatchPatternContainer.STOCKING_PAGE * 2)
                throw new IllegalArgumentException("stocking page of " + count + " entries");
            names = new String[count];
            amounts = new long[count];
            consumed = new long[count];
            for (int i = 0; i < count; i++) {
                names[i] = ByteBufUtils.readUTF8String(buf);
                amounts[i] = buf.readLong();
                consumed[i] = buf.readLong();
            }
        }
        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(window);
            buf.writeInt(page);
            buf.writeInt(total);
            ByteBufUtils.writeUTF8String(buf, filter);
            buf.writeBoolean(automatic);
            buf.writeInt(names.length);
            for (int i = 0; i < names.length; i++) {
                ByteBufUtils.writeUTF8String(buf, names[i]);
                buf.writeLong(amounts[i]);
                buf.writeLong(consumed[i]);
            }
        }
    }

    /**
     * Client half: hands the summary to the window it belongs to. The window id has to be the player's open one, so a
     * summary for a closed window lands nowhere - the same rule {@link PageHandler} applies in the other direction.
     */
    public static final class FluidHandler implements IMessageHandler<FluidMessage, IMessage> {

        @Override
        public IMessage onMessage(FluidMessage message, MessageContext ctx) {
            if (!ctx.side.isClient()) return null;
            final EntityPlayer player = Minecraft.getMinecraft().thePlayer;
            if (player == null || player.openContainer == null) return null;
            if (player.openContainer.windowId != message.window) return null;
            if (!(player.openContainer instanceof PEGTHatchPatternContainer)) return null;
            ((PEGTHatchPatternContainer) player.openContainer)
                .pe$applyFluidSummary(message.page, new FluidSummary(message.names, message.amounts, message.consumed, message.total, message.filter, message.automatic));
            return null;
        }
    }

    /** Client to server: one page request of the container the player has open. */
    public static final class PageMessage implements IMessage {

        private int window;
        private int inputView;
        private byte op;
        private int value;
        private String text;

        public PageMessage() {}

        PageMessage(int window, int inputView, byte op, int value, String text) {
            this.window = window;
            this.inputView = inputView;
            this.op = op;
            this.value = value;
            this.text = text;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            window = buf.readInt();
            inputView = buf.readInt();
            op = buf.readByte();
            value = buf.readInt();
            text = ByteBufUtils.readUTF8String(buf);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(window);
            buf.writeInt(inputView);
            buf.writeByte(op);
            buf.writeInt(value);
            ByteBufUtils.writeUTF8String(buf, text == null ? "" : text);
        }
    }

    public static final class PageHandler implements IMessageHandler<PageMessage, IMessage> {

        @Override
        public IMessage onMessage(final PageMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            pe$tasks.add(() -> {
                final PEGTHatchPatternContainer container = pe$inputWindow(player, message.window, message.inputView);
                if (container == null) return;
                if (message.op == PE_PAGE_OVERVIEW) {
                    final MTEHatchProjectEBase host = pe$host(player, container.pe$x(), container.pe$y(), container.pe$z());
                    if (host == null) return;
                    player.closeScreen();
                    host.pe$openRolePanel(player);
                } else {
                    container.pe$applyRequest(message.op, message.value, message.text);
                }
            });
            return null;
        }
    }

    /** Server-thread lookup shared by page controls and NEI drops. */
    static PEGTHatchPatternContainer pe$inputWindow(EntityPlayerMP player, int window, int inputView) {
        if (!(player.openContainer instanceof PEGTHatchPatternContainer container)) return null;
        return container.windowId == window && container.pe$matchesInputView(inputView)
            && container.canInteractWith(player) && container.isPlayerNotUsingContainer(player) ? container : null;
    }

    /**
     * Client to server: open a container of the hatch at these coordinates. {@code role} is the ordinal of the
     * {@link HatchRole} whose page is wanted, or {@code -1} for the pattern bus, which keeps the route it always had.
     */
    public static final class OpenRequestMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        private int role;

        public OpenRequestMessage() {}

        OpenRequestMessage(int x, int y, int z, int role) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.role = role;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            role = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeInt(role);
        }
    }

    public static final class OpenRequestHandler implements IMessageHandler<OpenRequestMessage, IMessage> {

        @Override
        public IMessage onMessage(final OpenRequestMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            final MTEHatchProjectEBase host = pe$host(player, message.x, message.y, message.z);
            if (host == null) return null;
            pe$tasks.add(new Runnable() {

                @Override
                public void run() {
                    if (message.role >= 0) {
                        // Roles 2, 3 and 8: the gui handler owns both the id and the "registered and on" gate, and it
                        // re-resolves the block from the tile before it opens anything.
                        PEGTHatchGuiHandler
                            .pe$openRole(player, HatchRole.byIndex(message.role), message.x, message.y, message.z);
                        return;
                    }
                    // The host re-checks distance, role and block type itself; this is the same entry the right click uses.
                    host.pe$openPatternGui(player);
                }
            });
            return null;
        }
    }

    /** The hatch at those coordinates, or null when there is none or the player is too far for the world to matter. */
    /**
     * The block at these coordinates, or {@code null} unless it is reachable and really is one of ours: <b>the one
     * resolver every client-to-server message goes through.</b> It answers three questions in one place - the chunk is
     * loaded, the player is within {@link #PE_MAX_DISTANCE_SQ} (a client cannot write to a block it could not click) and
     * the tile is an {@link MTEHatchProjectEBase} - so no message handler has to invent its own version of any of them.
     *
     * <p>Package private rather than private because {@link PeNeiGhostDishMessage}'s handler lives in its own file and
     * must use <b>this</b> check rather than a second one that could drift.</p>
     */
    /**
     * <b>The filter page the player actually has open</b>, or {@code null}. The two operations of roles 64/66 land here and
     * <b>not</b> on {@link #pe$host}, because the page is opened on the <em>sending</em> block's coordinates while the player
     * stands at the target (a wireless send can span any distance, and left-clicking the target is the only gesture that opens
     * this page) - the 8-block test in {@code pe$host} would drop every edit made from a distance.
     *
     * <p><b>What replaces that distance test.</b> Three things, and each of them is the page's own contract rather than a
     * second opinion: the container has to be this player's open one; the coordinates in the packet have to be that container's
     * block (so a hand built packet cannot edit another block's filter area through an unrelated open window); and the
     * container's own {@code canInteractWith} has to still hold, which is where the distance lives - eight blocks of the sender
     * <b>or</b> of the target, the same rule the window itself is kept open by.</p>
     *
     * <p>Package private rather than private because {@link PeNeiFilterDropMessage} - the NEI drag of the same page - must
     * land through <b>this</b> check as well, for exactly the same reason: a drag made while standing at the target would
     * fail {@code pe$host}'s 8-block test around the sender.</p>
     */
    static PEGTHatchWirelessFilterContainer pe$filterPage(EntityPlayerMP player, int x, int y, int z) {
        if (player == null) return null;
        if (!(player.openContainer instanceof PEGTHatchWirelessFilterContainer)) return null;
        final PEGTHatchWirelessFilterContainer page = (PEGTHatchWirelessFilterContainer) player.openContainer;
        if (page.x() != x || page.y() != y || page.z() != z) return null;
        if (!page.canInteractWith(player)) return null;
        return page;
    }

    /** Writes one target's mode on one channel from a packed {@code value}; every field is range checked here. */
    private static void pe$applyFilterMode(PEGTHatchWirelessFilterContainer page, int index, int value) {
        final HatchRole role = HatchRole.byIndex(index);
        if (role != HatchRole.WIRELESS_SEND_BUS && role != HatchRole.WIRELESS_SEND_HATCH) return;
        final int target = (value >> 8) & 0xF;
        if (target != page.target()) return;
        final byte channel = (byte) ((value >> 4) & 0x1);
        final int mode = value & 0x3;
        page.pe$setMode(channel, mode);
        page.host()
            .pe$setFilterMode(target, channel, mode);
    }

    static MTEHatchProjectEBase pe$host(EntityPlayerMP player, int x, int y, int z) {
        final World world = player.worldObj;
        if (world == null || !world.blockExists(x, y, z)) return null;
        final double dx = player.posX - (x + 0.5D);
        final double dy = player.posY - (y + 0.5D);
        final double dz = player.posZ - (z + 0.5D);
        if (dx * dx + dy * dy + dz * dz > PE_MAX_DISTANCE_SQ) return null;
        final TileEntity tile = world.getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity)) return null;
        final IMetaTileEntity mte = ((IGregTechTileEntity) tile).getMetaTileEntity();
        return mte instanceof MTEHatchProjectEBase ? (MTEHatchProjectEBase) mte : null;
    }

    /** The shared "the controller lists nothing" row array, so an empty section costs no array per packet. */
    private static final ModuleRow[] PE_NO_ROWS = new ModuleRow[0];

    /**
     * One row of the role panel's submodule section: a submodule of the chamber's controller as the server listed it.
     *
     * <p><b>Why the row carries the name and not a key.</b> {@code MTEMultiBlockBase#getLocalName()} is already resolved
     * by GregTech's own language manager on the server ({@code MetaTileEntity:192}), and the class simple name a block
     * without a translation falls back to exists only as a server side class as well, so the resolution happens once,
     * where the class is, and the client draws the words it was handed. Shipping a key and translating on the client
     * would need the fallback name beside it, i.e. two strings per row for something the server can settle.</p>
     *
     * <p>{@code x,y,z} is the module's controller block, which is both what the panel prints and the identity the toggle
     * sends back ({@link MTEHatchProjectEBase#pe$setChildExcluded(int, int, int, boolean)}); {@code excluded} is that
     * chamber's answer for that identity at the moment the packet was built.</p>
     */
    public static final class ModuleRow {

        private final String name;
        private final int x;
        private final int y;
        private final int z;
        private final boolean excluded;

        public ModuleRow(String name, int x, int y, int z, boolean excluded) {
            this.name = name == null ? "" : name;
            this.x = x;
            this.y = y;
            this.z = z;
            this.excluded = excluded;
        }

        /** The name the panel prints: the block's own name, or its class simple name; never empty. */
        public String pe$name() {
            return name;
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

        /** Whether the chamber does <b>not</b> inherit to this submodule; the row's toggle shows this answer. */
        public boolean pe$excluded() {
            return excluded;
        }
    }

    /**
     * Client to server: one row of the role panel's submodule section - the chamber at {@code (x,y,z)} and the submodule
     * whose controller block stands at {@code (moduleX,moduleY,moduleZ)}, which is the identity
     * {@link MTEHatchProjectEBase#pe$setChildExcluded(int, int, int, boolean)} stores.
     *
     * <p><b>Why a message of its own.</b> {@link RoleMessage} carries one block position plus a role index and a single
     * {@code int}; a row toggle names a second block position next to the chamber, so it cannot be said there without a
     * second position field - and adding one would make every role switch carry three integers it never reads. The
     * server-to-client half was extended instead of adding a second message ({@link OpenMessage}), because the section
     * has to travel with every re-push anyway.</p>
     */
    public static final class SubmoduleMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        private int moduleX;
        private int moduleY;
        private int moduleZ;
        /** The state the clicked row asks for; the block decides whether it can store it. */
        private boolean excluded;

        public SubmoduleMessage() {}

        SubmoduleMessage(int x, int y, int z, int moduleX, int moduleY, int moduleZ, boolean excluded) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.moduleX = moduleX;
            this.moduleY = moduleY;
            this.moduleZ = moduleZ;
            this.excluded = excluded;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            moduleX = buf.readInt();
            moduleY = buf.readInt();
            moduleZ = buf.readInt();
            excluded = buf.readBoolean();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeInt(moduleX);
            buf.writeInt(moduleY);
            buf.writeInt(moduleZ);
            buf.writeBoolean(excluded);
        }
    }

    public static final class SubmoduleHandler implements IMessageHandler<SubmoduleMessage, IMessage> {

        @Override
        public IMessage onMessage(SubmoduleMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            pe$tasks.add(() -> {
                final MTEHatchProjectEBase host = pe$host(player, message.x, message.y, message.z);
                if (host == null) return;
                host.pe$setChildExcluded(message.moduleX, message.moduleY, message.moduleZ, message.excluded);
                // Answered the way the master switch row is answered (RoleHandler: the switch re-opens the panel): the
                // rows are drawn from the open packet, so the click gets a fresh one instead of a row patched on the
                // client - which is also what corrects a refused click, e.g. the one that would have been the 65th
                // excluded position.
                host.pe$openRolePanel(player);
            });
            return null;
        }
    }

    public static final class OpenMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        // The three role masks are long[] of HatchRole.words() words: one bit per row, row n in word n >>> 6 at bit n & 63
        // (HatchRole.word()/bit()), which is what keeps rows 64-66 from folding onto rows 0-2. The wire carries the words
        // in order, low word first, so the reader allocates from the same width the writer used (HatchRole.words()).
        private long[] registered = HatchRole.newMask();
        private long[] active = HatchRole.newMask();
        private long[] supported = HatchRole.newMask();
        private int meState;
        private int meCache;
        /** Role 16's requested computation at the moment the window opened ({@code PE_COMPUTATION_*} range). */
        private long computation;
        /** Role 18's own computation at the moment the window opened ({@code PE_DEBUG_COMPUTATION_*} range). */
        private long debugComputation;
        private int harmonyTime;
        private int harmonyChance;
        /** The submodule switch of this block; see {@link MTEHatchProjectEBase#pe$childInherit()}. */
        private boolean childInherit;
        /** Excluded submodule positions this block stores; see {@link MTEHatchProjectEBase#pe$childExcludeCount()}. */
        private int childExcludeCount;
        /** The controller's modules as the server listed them; empty when there is no controller or it lists nothing. */
        private ModuleRow[] moduleRows = PE_NO_ROWS;
        // Roles 31 and 32's parameters at the moment the window opened. They travel here for the reason the two ME numbers
        // and the submodule rows do: only the block holds them, and every write is answered with this same packet, so the
        // panel never keeps a number of its own that the server has moved on from (see MTEHatchProjectEBase#pe$setBeamParameter).
        /** Role 31's beam energy, {@code PE_BEAM_ENERGY_MIN}..{@code PE_BEAM_ENERGY_MAX} keV. */
        private int beamEnergy;
        /** Role 31's focus, {@code PE_BEAM_FOCUS_MIN}..{@code PE_BEAM_FOCUS_MAX}. */
        private int beamFocus;
        /** Role 31's photon toggle; {@code true} makes the beam a photon whatever the selector says. */
        private boolean beamPhoton;
        /** Role 31's particle selector, {@code PE_BEAM_PARTICLE_MIN}..{@code PE_BEAM_PARTICLE_MAX}. */
        private int beamParticle;
        /** Role 31's frequency, {@code PE_FREQUENCY_MIN}..{@code PE_FREQUENCY_MAX}. */
        private int beamFrequency;
        /** Role 32's frequency, on the same range. */
        private int beamObserverFrequency;
        /**
         * The five PCB factory grants of the block, as a {@code PePcbUpgrade} bit mask. It travels here for the reason the
         * two ME numbers do: only the server holds a grant, and the pane that sells the rows is drawn from this mask - the
         * same packet is also the answer to every purchase ({@code MTEHatchProjectEBase#pe$openRolePanel}), so the panel
         * never keeps a copy the block has moved on from.
         */
        private int pcbMask;
        /**
         * Role 57's ten PCB parameters as {@link PePcbParams#pe$wireA} and {@link PePcbParams#pe$wireB} pack them. Two ints
         * rather than ten fields for the reason the mask above is one: the pack and the unpack live in
         * {@link PePcbParams} together with the domain, so neither side of the wire can drift from the other. They travel
         * in this packet because only the block stores a parameter, and this packet is also the answer to every change
         * ({@code MTEHatchProjectEBase#PE_OP_PCB_PARAM}).
         */
        private int pcbParamsA;
        private int pcbParamsB;
        /**
         * The line width the PCB pane prints its My/Mt/Mc/eta line for, in tenths of a um as {@link #pe$packWUm} packs it;
         * {@code 0} means the block could not resolve a host and the panel falls back to
         * {@link PePcbFormula#PE_DEFAULT_W}. It travels here for the reason the mask above does: only the server can resolve
         * a controller, and the pane is drawn from this number alone.
         */
        private int pcbWUm10;
        /**
         * The three facts about role 57 that are not a number of it: whether this block's six switches are independent,
         * whether it carries the celestial switch, and whether that switch is on - as
         * {@code MTEHatchProjectEBase#pe$pcbExtra()} packs them. They travel for the reason the two words above do: the
         * flag policy decides how the panel decodes those words (a celestial set may hold S and O at once, and a panel
         * that decoded it as a button group would hide one of them), and the mode itself exists only on the server.
         */
        private int pcbExtra;

        public int atomMultiplier = 1500;
        public boolean inputIsolated;

        public OpenMessage() {}

        OpenMessage(int x, int y, int z, long[] registered, long[] active, long[] supported, int meState, int meCache,
            long computation, long debugComputation, int harmonyTime, int harmonyChance, boolean childInherit,
            int childExcludeCount, ModuleRow[] moduleRows, int beamEnergy, int beamFocus, boolean beamPhoton,
            int beamParticle, int beamFrequency, int beamObserverFrequency, int pcbMask, int pcbParamsA,
            int pcbParamsB, int pcbWUm10, int pcbExtra) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.registered = HatchRole.copyMask(registered);
            this.active = HatchRole.copyMask(active);
            this.supported = HatchRole.copyMask(supported);
            this.meState = meState;
            this.meCache = meCache;
            this.computation = computation;
            this.debugComputation = debugComputation;
            this.harmonyTime = harmonyTime;
            this.harmonyChance = harmonyChance;
            this.childInherit = childInherit;
            this.childExcludeCount = childExcludeCount;
            this.moduleRows = moduleRows == null ? PE_NO_ROWS : moduleRows;
            this.beamEnergy = beamEnergy;
            this.beamFocus = beamFocus;
            this.beamPhoton = beamPhoton;
            this.beamParticle = beamParticle;
            this.beamFrequency = beamFrequency;
            this.beamObserverFrequency = beamObserverFrequency;
            this.pcbMask = pcbMask;
            this.pcbParamsA = pcbParamsA;
            this.pcbParamsB = pcbParamsB;
            this.pcbWUm10 = pcbWUm10;
            this.pcbExtra = pcbExtra;
        }

        /** The block's PCB factory grants, see {@code MTEHatchProjectEBase#pe$pcbUpgrades()}. */
        public int pe$pcbMask() {
            return pcbMask;
        }

        /**
         * The block's ten PCB parameters, decoded on the way out: the panel reads values, never the two words, so the
         * packing stays the one class that owns the domain (see {@link PePcbParams#pe$fromWire}).
         */
        public PePcbParams pe$pcbParams() {
            return PePcbParams.pe$fromWire(pcbParamsA, pcbParamsB);
        }

        /**
         * The line width the pane's My/Mt/Mc/eta line is computed at, in tenths of a um; {@code 0} for "the block could not
         * resolve a host", which the panel draws as the formula's default width and says so.
         */
        public int pe$pcbWUm10() {
            return pcbWUm10;
        }

        /** Role 57's three non numeric facts, as {@code MTEHatchProjectEBase#pe$pcbExtra()} packs them. */
        public int pe$pcbExtra() {
            return pcbExtra;
        }

        /** Role 31's beam energy as the block holds it; see {@code MTEHatchProjectEBase#pe$beamEnergy()}. */
        public int pe$beamEnergy() {
            return beamEnergy;
        }

        /** Role 31's focus as the block holds it; see {@code MTEHatchProjectEBase#pe$beamFocus()}. */
        public int pe$beamFocus() {
            return beamFocus;
        }

        /** Role 31's photon toggle; see {@code MTEHatchProjectEBase#pe$beamPhotonMode()}. */
        public boolean pe$beamPhoton() {
            return beamPhoton;
        }

        /** Role 31's particle selector; see {@code MTEHatchProjectEBase#pe$beamParticle()}. */
        public int pe$beamParticle() {
            return beamParticle;
        }

        /** Role 31's frequency; see {@code MTEHatchProjectEBase#pe$beamFrequency()}. */
        public int pe$beamFrequency() {
            return beamFrequency;
        }

        /** Role 32's frequency; see {@code MTEHatchProjectEBase#pe$beamObserverFrequency()}. */
        public int pe$beamObserverFrequency() {
            return beamObserverFrequency;
        }

        /** ME link flags of the tile, see {@code MTEHatchProjectEBase.PE_ME_*}. */
        public int pe$meState() {
            return meState;
        }

        /** Stacks waiting in the ME output cache at the moment the window opened. */
        public int pe$meCache() {
            return meCache;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            registered = pe$readMask(buf);
            active = pe$readMask(buf);
            supported = pe$readMask(buf);
            meState = buf.readInt();
            meCache = buf.readInt();
            computation = buf.readLong();
            debugComputation = buf.readLong();
            harmonyTime = buf.readInt();
            harmonyChance = buf.readInt();
            childInherit = buf.readBoolean();
            childExcludeCount = buf.readInt();
            beamEnergy = buf.readInt();
            beamFocus = buf.readInt();
            beamPhoton = buf.readBoolean();
            beamParticle = buf.readInt();
            beamFrequency = buf.readInt();
            beamObserverFrequency = buf.readInt();
            pcbMask = buf.readInt();
            pcbParamsA = buf.readInt();
            pcbParamsB = buf.readInt();
            pcbWUm10 = buf.readInt();
            pcbExtra = buf.readInt();
            // Bounded by the block's own cap on the reading side too: a count the sender could not have produced means
            // the stream is not this packet any more, and a partial read would hand the panel rows that never existed.
            final int rows = buf.readInt();
            if (rows < 0 || rows > MTEHatchProjectEBase.PE_CHILD_EXCLUDE_MAX) {
                throw new IllegalStateException("ProjectE hatch panel: " + rows + " submodule rows");
            }
            moduleRows = rows == 0 ? PE_NO_ROWS : new ModuleRow[rows];
            for (int i = 0; i < rows; i++) {
                final String name = ByteBufUtils.readUTF8String(buf);
                final int moduleX = buf.readInt();
                final int moduleY = buf.readInt();
                final int moduleZ = buf.readInt();
                moduleRows[i] = new ModuleRow(name, moduleX, moduleY, moduleZ, buf.readBoolean());
            }
            atomMultiplier = buf.readInt();
            inputIsolated = buf.readBoolean();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            pe$writeMask(buf, registered);
            pe$writeMask(buf, active);
            pe$writeMask(buf, supported);
            buf.writeInt(meState);
            buf.writeInt(meCache);
            buf.writeLong(computation);
            buf.writeLong(debugComputation);
            buf.writeInt(harmonyTime);
            buf.writeInt(harmonyChance);
            buf.writeBoolean(childInherit);
            buf.writeInt(childExcludeCount);
            buf.writeInt(beamEnergy);
            buf.writeInt(beamFocus);
            buf.writeBoolean(beamPhoton);
            buf.writeInt(beamParticle);
            buf.writeInt(beamFrequency);
            buf.writeInt(beamObserverFrequency);
            buf.writeInt(pcbMask);
            buf.writeInt(pcbParamsA);
            buf.writeInt(pcbParamsB);
            buf.writeInt(pcbWUm10);
            buf.writeInt(pcbExtra);
            buf.writeInt(moduleRows.length);
            for (ModuleRow row : moduleRows) {
                ByteBufUtils.writeUTF8String(buf, row.pe$name());
                buf.writeInt(row.pe$x());
                buf.writeInt(row.pe$y());
                buf.writeInt(row.pe$z());
                buf.writeBoolean(row.pe$excluded());
            }
            buf.writeInt(atomMultiplier);
            buf.writeBoolean(inputIsolated);
        }

        /**
         * One role mask on the wire: {@link HatchRole#words()} longs, low word first.
         *
         * <p>The width is asked of the role table on both ends rather than being a constant, so a future row past
         * {@code 1L << 127} grows the packet with it instead of silently truncating - the same rule the save follows
         * ({@link HatchRole#pe$writeMask}).</p>
         */
        private static void pe$writeMask(ByteBuf buf, long[] mask) {
            for (int i = 0; i < HatchRole.words(); i++) {
                buf.writeLong(mask != null && i < mask.length ? mask[i] : 0L);
            }
        }

        /** The reader of {@link #pe$writeMask(ByteBuf, long[])}; both use {@link HatchRole#words()} as the width. */
        private static long[] pe$readMask(ByteBuf buf) {
            final long[] mask = HatchRole.newMask();
            for (int i = 0; i < mask.length; i++) mask[i] = buf.readLong();
            return mask;
        }
    }

    public static final class RoleMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        private int index;
        private byte op;
        /** The number of {@link MTEHatchProjectEBase#PE_OP_COMPUTATION}; {@code 0} for every other operation. */
        private int value;

        private String mode = "";

        public RoleMessage() {}

        RoleMessage(int x, int y, int z, int index, byte op, int value) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.index = index;
            this.op = op;
            this.value = value;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            index = buf.readByte();
            op = buf.readByte();
            value = buf.readInt();
            if (op == MTEHatchProjectEBase.PE_OP_SECOND_SELF_SELECT) {
                mode = ByteBufUtils.readUTF8String(buf);
                if (mode.length() > 256) throw new IllegalArgumentException("Second-self mode too long");
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeByte(index);
            buf.writeByte(op);
            buf.writeInt(value);
            if (op == MTEHatchProjectEBase.PE_OP_SECOND_SELF_SELECT) ByteBufUtils.writeUTF8String(buf, mode);
        }
    }

    public static final class OpenHandler implements IMessageHandler<OpenMessage, IMessage> {

        @Override
        public IMessage onMessage(OpenMessage message, MessageContext ctx) {
            if (ctx.side.isClient()) {
                PEGTHatchClient.openGui(
                    message.x,
                    message.y,
                    message.z,
                    message.registered,
                    message.active,
                    message.supported,
                    message.meState,
                    message.meCache,
                    message.computation,
                    message.debugComputation,
                    message.harmonyTime,
                    message.harmonyChance,
                    message.childInherit,
                    message.childExcludeCount,
                    message.moduleRows,
                    message.beamEnergy,
                    message.beamFocus,
                    message.beamPhoton,
                    message.beamParticle,
                    message.beamFrequency,
                    message.beamObserverFrequency,
                    message.pcbMask,
                    message.pcbParamsA,
                    message.pcbParamsB,
                    message.pe$pcbWUm10(),
                    message.pe$pcbExtra(),
                    message.atomMultiplier,
                    message.inputIsolated);
            }
            return null;
        }
    }

    public static final class RoleHandler implements IMessageHandler<RoleMessage, IMessage> {

        @Override
        public IMessage onMessage(RoleMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            pe$tasks.add(() -> {
                // 角色 64/66 的筛选页：这三条 op 的方块就是"玩家正开着的那一页"那台方块，而那一页可能开在离玩家很远的
                // 发送方身上（玩家站在目标旁边按左键），所以它们不能走下面的 pe$host —— 那条路要求玩家在坐标 8 格内。
                // 判据改成"这一页自己"：see pe$filterPage.
                if (message.op == PE_OP_WIRELESS_FILTER_PAGE || message.op == PE_OP_WIRELESS_FILTER_MODE
                    || message.op == PE_OP_WIRELESS_FILTER_CELL) {
                    final PEGTHatchWirelessFilterContainer page = pe$filterPage(
                        player,
                        message.x,
                        message.y,
                        message.z);
                    if (page == null) return;
                    if (message.op == PE_OP_WIRELESS_FILTER_PAGE) {
                        page.pe$setPage(message.value);
                    } else if (message.op == PE_OP_WIRELESS_FILTER_MODE) {
                        pe$applyFilterMode(page, message.index, message.value);
                    } else {
                        // 一格：光标栈在容器里读，解析与写入是 PeWirelessFilter#pe$mark（NEI 拖拽走同一个函数）。
                        page.pe$applyCell(message.value, player);
                    }
                    return;
                }
                final MTEHatchProjectEBase host = pe$host(player, message.x, message.y, message.z);
                if (host == null) return;
                if (message.op == MTEHatchProjectEBase.PE_OP_SECOND_SELF_SELECT) {
                    if (HatchRole.byIndex(message.index) != HatchRole.SECOND_SELF_STACK) return;
                    if (host.pe$selectSecondSelfMap(message.mode)) host.pe$markSecondSelfChanged();
                } else {
                    host.pe$applyFromGui(player, message.index, message.op, message.value);
                }
                // The switch is answered the way the three step operations are: the panel's row is drawn from the open
                // packet, so a click is answered with a fresh one instead of a label patched on the client.
                if (message.op == MTEHatchProjectEBase.PE_OP_COMPUTATION
                    || message.op == MTEHatchProjectEBase.PE_OP_HARMONY_TIME
                    || message.op == MTEHatchProjectEBase.PE_OP_HARMONY_CHANCE
                    || message.op == MTEHatchProjectEBase.PE_OP_CHILD_INHERIT
                    || message.op == MTEHatchProjectEBase.PE_OP_INPUT_ISOLATION
                    || message.op == MTEHatchProjectEBase.PE_OP_ATOM_MULTIPLIER) host.pe$openRolePanel(player);
                // Role 29's two lines are block state the open packet has no field for - the claimed map and the conflict
                // flag - so its operation is answered the way role 27's exponent is: the description packet is the only
                // channel that carries them, and the panel would otherwise keep printing the claim from before the click.
                // Issued here as well as in the block's own handler, so a panel that never sees the second one still
                // refreshes.
                if (message.op == MTEHatchProjectEBase.PE_OP_SECOND_SELF
                    || message.op == MTEHatchProjectEBase.PE_OP_SECOND_SELF_SELECT) {
                    host.pe$openRolePanel(player);
                    final IGregTechTileEntity base = host.getBaseMetaTileEntity();
                    if (base != null && base.isServerSide()) base.issueTileUpdate();
                }
            });
            return null;
        }

    }

    /**
     * Client to server: role 18's parameter, <b>typed</b> by the player into the role panel's text field.
     *
     * <p><b>Why a message of its own.</b> {@link RoleMessage} carries an {@code int} step plus a panel operation, which is
     * all a pair of buttons needs; a typed figure is a {@code long} - the range is
     * {@link MTEHatchProjectEBase#PE_DEBUG_COMPUTATION_MIN}..{@link MTEHatchProjectEBase#PE_DEBUG_COMPUTATION_MAX}, i.e. up
     * to 2^60 - and {@link PageMessage}'s text belongs to the container window, which the role panel does not have. The
     * block is therefore resolved from its coordinates ({@link #pe$host}), the same route {@link RoleHandler} takes.</p>
     */
    /**
     * Client to server: exclude ({@code excluded}) or re-include one submodule of the chamber at these coordinates. The
     * block applies it through {@link MTEHatchProjectEBase#pe$setChildExcluded(int, int, int, boolean)} and the answer is
     * a fresh open packet, the shape {@link #sendOp} has for the master switch row.
     */
    public static void sendSubmodule(int x, int y, int z, int moduleX, int moduleY, int moduleZ, boolean excluded) {
        if (pe$channel == null) return;
        pe$channel.sendToServer(new SubmoduleMessage(x, y, z, moduleX, moduleY, moduleZ, excluded));
    }

    public static final class SetComputationMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        /** The role the value belongs to; {@link HatchRole#DEBUG_DATA_HATCH} is the only index the handler answers. */
        private int index;
        /** The number as the client parsed it; range and refusal are the block's, see the handler. */
        private long value;

        public SetComputationMessage() {}

        SetComputationMessage(int x, int y, int z, int index, long value) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.index = index;
            this.value = value;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            index = buf.readInt();
            value = buf.readLong();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeInt(index);
            buf.writeLong(value);
        }
    }

    /**
     * Server half of {@link SetComputationMessage}: the index has to name role 18, the block is resolved from the
     * coordinates, and the write itself is queued on the server tick like every other operation of this file (a handler runs
     * on the netty thread). The whole panel is re-pushed afterwards, so the text field ends up showing the value the block
     * really holds - clamped, and refused outright while the role is not registered.
     */
    public static final class SetComputationHandler implements IMessageHandler<SetComputationMessage, IMessage> {

        @Override
        public IMessage onMessage(final SetComputationMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            // The row index is client input like every other field of a packet: only role 18 owns a typed value.
            if (HatchRole.byIndex(message.index) != HatchRole.DEBUG_DATA_HATCH) return null;
            pe$tasks.add(new Runnable() {

                @Override
                public void run() {
                    final MTEHatchProjectEBase host = pe$host(player, message.x, message.y, message.z);
                    if (host == null) return;
                    host.pe$setDebugComputation(player, message.value);
                    // The answer is the panel itself: it carries the block's clamped value back to the field.
                    host.pe$openRolePanel(player);
                }
            });
            return null;
        }
    }

    /**
     * Client to server: one of roles 31 and 32's parameters ({@link MTEHatchProjectEBase#PE_BEAM_FIELD_ENERGY} and its
     * siblings). The role index and the field both come from the client, so the handler checks that they agree before the
     * block is asked to write anything.
     */
    public static final class SetBeamParameterMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        /** The role the panel was showing; only the two quantum rows are answered. */
        private int index;
        /** Which of that role's parameters; see {@link MTEHatchProjectEBase#PE_BEAM_FIELD_ENERGY} and its siblings. */
        private int field;
        /** The number as the client parsed it; range and storage are the block's, see its handler. */
        private int value;

        public SetBeamParameterMessage() {}

        SetBeamParameterMessage(int x, int y, int z, int index, int field, int value) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.index = index;
            this.field = field;
            this.value = value;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            index = buf.readInt();
            field = buf.readInt();
            value = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeInt(index);
            buf.writeInt(field);
            buf.writeInt(value);
        }
    }

    /**
     * Server half of {@link SetBeamParameterMessage}: the role has to be one of the two quantum rows, the block comes from the
     * coordinates (never from the packet), and the write is queued on the server tick like every other operation of this
     * file, because a handler runs on the netty thread.
     *
     * <p>The answer is the panel itself, exactly like role 18's field: a fresh open packet carries the block's clamped
     * numbers back, so a value above the ceiling shows as the ceiling instead of as what was typed
     * ({@code MTEHatchProjectEBase#pe$setBeamParameter} stores the clamped one).</p>
     */
    public static final class SetBeamParameterHandler implements IMessageHandler<SetBeamParameterMessage, IMessage> {

        @Override
        public IMessage onMessage(final SetBeamParameterMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            // Client input like every other field of a packet: only the two quantum rows own a beam parameter.
            final HatchRole role = HatchRole.byIndex(message.index);
            if (role != HatchRole.QUANTUM_BEAM_EMITTER && role != HatchRole.QUANTUM_BEAM_OBSERVER) return null;
            pe$tasks.add(new Runnable() {

                @Override
                public void run() {
                    final MTEHatchProjectEBase host = pe$host(player, message.x, message.y, message.z);
                    if (host == null) return;
                    host.pe$setBeamParameter(role, message.field, message.value);
                    // Refused and accepted alike are answered the same way: the panel re-pushes what the block holds.
                    host.pe$openRolePanel(player);
                }
            });
            return null;
        }
    }

    // ---------------------------------------------------------------- roles 57 and 58: the bee nests' snapshot

    /**
     * <b>Everything a bee page draws, in one immutable object.</b> Built on the server from the nest itself
     * ({@link #pe$of}) and on the client from the message below.
     *
     * <p><b>Why it is a message and not more bars.</b> The container's progress-bar channel carries one {@code int} per
     * id: the six population rates are {@code long}s ({@code PeBeeSwarm} saturates at {@code Long.MAX_VALUE}) and the
     * three rows are allele registry UIDs, which are strings. Splitting a rate across two bars, or truncating it into one,
     * is the one thing a page that prints the number must never do. The species UIDs travel as strings, exactly as the
     * port stores them.</p>
     *
     * <p>Immutable and answered defensively: every array is copied on the way in and every accessor is bounds checked, so
     * a message whose counts disagree with the build cannot throw on the draw thread.</p>
     */
    public static final class BeeSnapshot {

        /** The state before the server has said anything: no rows stored, no picks, tab 0, status {@code IDLE}. */
        public static final BeeSnapshot EMPTY = pe$empty();

        private final String[] species;
        private final long[] rates;
        private final boolean[] frozen;
        private final int[] selections;
        private final int[] alleles;
        private final int type;
        private final int tab;
        private final int cooldown;
        private final int status;
        /** The pair's mutation candidates in picker order, empty on the red nest, which does not choose (D14). */
        private final String[] cross;
        private final int crossIndex;

        private BeeSnapshot(String[] species, long[] rates, boolean[] frozen, int[] selections, int[] alleles, int type,
            int tab, int cooldown, int status, String[] cross, int crossIndex) {
            this.species = pe$copy(species, MTEHatchBeePort.PE_SPECIES_ROWS);
            this.rates = pe$copy(rates, MTEHatchBeePort.PE_SPECIES_ROWS * 2);
            this.frozen = pe$copy(frozen, MTEHatchBeePort.PE_SPECIES_ROWS);
            this.selections = pe$copy(selections, MTEHatchBeePort.PE_ROW_COUNT);
            this.alleles = pe$copy(alleles, MTEHatchBeePort.PE_ALLELE_ROWS);
            this.type = type;
            this.tab = tab;
            this.cooldown = cooldown;
            this.status = status;
            this.cross = pe$copyCross(cross);
            this.crossIndex = crossIndex;
        }

        /** The empty state of a window the server has not described yet; the picks start at "none", as the nest's do. */
        private static BeeSnapshot pe$empty() {
            final int[] none = new int[MTEHatchBeePort.PE_ALLELE_ROWS];
            for (int row = 0; row < none.length; row++) none[row] = -1;
            return new BeeSnapshot(new String[0], new long[0], new boolean[0], new int[0], none, 0, 0, 0,
                MTEHatchBeePort.PE_BEE_STATUS_IDLE, new String[0], 0);
        }

        /**
         * Reads a nest's whole display state. Server side only, and only on the port the window belongs to: the client's
         * copy of a port carries no population (that lives in the server's {@code WorldSavedData}), which is why the
         * client never builds a snapshot of its own.
         */
        static BeeSnapshot pe$of(MTEHatchBeePort port) {
            final int[] selections = new int[MTEHatchBeePort.PE_ROW_COUNT];
            for (int row = 0; row < selections.length; row++) selections[row] = port.pe$selection(row);
            final int[] alleles = new int[MTEHatchBeePort.PE_ALLELE_ROWS];
            for (int row = 0; row < alleles.length; row++) alleles[row] = port.pe$alleleIndex(row);
            return new BeeSnapshot(
                port.pe$speciesUids(),
                port.pe$speciesRates(),
                port.pe$speciesFrozen(),
                selections,
                alleles,
                port.pe$beeTypeChoice(),
                port.pe$opTab(),
                port.pe$cooldownTicks(),
                port.pe$statusCode(),
                // 列表先读、下标后读：pe$crossResults() 那一趟（也就是第 2 页签那一趟）就是按当前候选数把存档里的下标钳回来的地方（D14）。
                port.pe$crossResults(),
                port.pe$crossIndex());
        }

        /** One row's species UID, {@code null} where the row holds nothing. */
        public String speciesUid(int row) {
            final String uid = row < 0 || row >= species.length ? "" : species[row];
            return uid == null || uid.isEmpty() ? null : uid;
        }

        /** One row's rate of {@code column} 0 (males) or 1 (females); {@code 0} where the row holds nothing. */
        public long rate(int row, int column) {
            final int index = row * 2 + column;
            return index < 0 || index >= rates.length ? 0L : rates[index];
        }

        public boolean frozen(int row) {
            return row >= 0 && row < frozen.length && frozen[row];
        }

        /** One of the thirteen six-state selectors ({@code 0..5}, see {@code MTEHatchBeePort#pe$selection}). */
        public int selection(int row) {
            return row < 0 || row >= selections.length ? 0 : selections[row];
        }

        /** One allele picker's index, {@code -1} for "no pick". */
        public int allele(int row) {
            return row < 0 || row >= alleles.length ? -1 : alleles[row];
        }

        public int type() {
            return type;
        }

        public int tab() {
            return tab;
        }

        public int cooldown() {
            return cooldown;
        }

        public int status() {
            return status;
        }

        /**
         * The pair's mutation candidates in picker order (D14): the pan nest's list, empty on the red nest, which draws
         * its result instead of offering one. Copied out, so a draw loop cannot reorder the list the wire sent.
         */
        public String[] crossResults() {
            return cross.clone();
        }

        /** Which candidate the pan nest chose, an index into {@link #crossResults()}. */
        public int crossIndex() {
            return crossIndex;
        }

        /**
         * Whether {@code other} carries exactly these numbers - the nest's change detection
         * ({@code PEGTHatchPatternContainer#pe$syncBee}): a window whose snapshot did not move costs no packet.
         *
         * <p>The gate is the one field compared in whole seconds rather than as stored ({@link #pe$gateSeconds}): it is
         * the only field that moves on every tick, and comparing it raw meant no tick of a gate ever compared equal.</p>
         */
        public boolean pe$sameAs(BeeSnapshot other) {
            if (other == null) return false;
            if (type != other.type || tab != other.tab || status != other.status) return false;
            if (pe$gateSeconds(cooldown) != pe$gateSeconds(other.cooldown)) return false;
            for (int i = 0; i < selections.length; i++) {
                if (selections[i] != other.selections[i]) return false;
            }
            for (int i = 0; i < alleles.length; i++) {
                if (alleles[i] != other.alleles[i]) return false;
            }
            for (int i = 0; i < rates.length; i++) {
                if (rates[i] != other.rates[i]) return false;
            }
            for (int i = 0; i < frozen.length; i++) {
                if (frozen[i] != other.frozen[i]) return false;
            }
            for (int i = 0; i < species.length; i++) {
                final String mine = species[i] == null ? "" : species[i];
                final String theirs = other.species[i] == null ? "" : other.species[i];
                if (!mine.equals(theirs)) return false;
            }
            // 候选列表也要比：同一个下标在候选变了以后是另一个品种，而列表本身（换了 D 槽、卸了个模组）一变，键上的字就得跟着变。
            if (cross.length != other.cross.length || crossIndex != other.crossIndex) return false;
            for (int i = 0; i < cross.length; i++) {
                if (!cross[i].equals(other.cross[i])) return false;
            }
            return true;
        }

        /**
         * The gate in whole seconds, rounded up - the very number the page prints behind {@code pe.gt.hatch.gui.bee_gate}
         * ({@code PEGTHatchPatternGui} divides the same way).
         *
         * <p><b>Why the comparison is not on the counter itself.</b> The red nest takes one tick off this field every
         * tick, so a raw compare answered "changed" on all two hundred ticks of a ten second gate: the page received one
         * small packet per tick for a countdown that only has ten visible states, and neither an idle nor a gated nest
         * ever reached the "no change, no packet" rule. Comparing the seconds it displays leaves one packet per second of
         * the gate and lets the countdown step once a second, as the page draws it.</p>
         *
         * <p>{@code long} arithmetic because this number comes back out of NBT without an upper bound: a hand-edited save
         * may hold {@code Integer.MAX_VALUE} ticks, and adding the nineteen here would wrap the sum negative.</p>
         */
        private static int pe$gateSeconds(int cooldown) {
            if (cooldown <= 0) return 0;
            final long ticks = (long) cooldown + MTEHatchBeePort.PE_TICKS_PER_SECOND - 1L;
            return (int) (ticks / MTEHatchBeePort.PE_TICKS_PER_SECOND);
        }

        /** A string array of that length with no null in it: {@code ByteBufUtils} refuses a null, and so does the map. */
        private static String[] pe$copy(String[] from, int length) {
            final String[] copy = new String[length];
            for (int i = 0; i < length; i++) copy[i] = from == null || i >= from.length || from[i] == null ? "" : from[i];
            return copy;
        }

        private static long[] pe$copy(long[] from, int length) {
            final long[] copy = new long[length];
            for (int i = 0; i < length; i++) copy[i] = from == null || i >= from.length ? 0L : from[i];
            return copy;
        }

        private static boolean[] pe$copy(boolean[] from, int length) {
            final boolean[] copy = new boolean[length];
            for (int i = 0; i < length; i++) copy[i] = from != null && i < from.length && from[i];
            return copy;
        }

        private static int[] pe$copy(int[] from, int length) {
            final int[] copy = new int[length];
            for (int i = 0; i < length; i++) copy[i] = from == null || i >= from.length ? 0 : from[i];
            return copy;
        }

        /**
         * The candidate list as this object holds it: no null entry ({@code ByteBufUtils} refuses one) and never longer
         * than {@code MTEHatchBeePort.PE_CROSS_MAX}, so the count on the wire is bounded on both ends by construction.
         */
        private static String[] pe$copyCross(String[] from) {
            if (from == null) return new String[0];
            final int length = Math.min(from.length, MTEHatchBeePort.PE_CROSS_MAX);
            final String[] copy = new String[length];
            for (int i = 0; i < length; i++) copy[i] = from[i] == null ? "" : from[i];
            return copy;
        }
    }

    /** Server to one player: the display state of the bee nest in the window {@code window}; see {@link BeeSnapshot}. */
    public static void sendBee(EntityPlayerMP player, int window, BeeSnapshot snapshot) {
        if (pe$channel == null || player == null || snapshot == null) return;
        pe$channel.sendTo(new BeeMessage(window, snapshot), player);
    }

    /**
     * The wire form of {@link BeeSnapshot}: a window id, three UIDs, six rates as {@code long}, three freeze flags,
     * thirteen selections and twelve allele indices, then the bee type, the tab, the status code and the gate countdown,
     * and last the cross-breed's candidate list with the chosen index (D14).
     *
     * <p>Every count is fixed by {@code MTEHatchBeePort}'s own constants on both sides except the candidate list's, which
     * is length-prefixed by its nature, and that one is capped at {@code MTEHatchBeePort.PE_CROSS_MAX} on both sides: the
     * writer clamps the count it emits and writes exactly that many entries, and the reader caps the count it is handed
     * before a single entry is read. A truncated or hostile packet therefore cannot ask this message to allocate, a count
     * this build should not have sent is answered by reading no entries at all, and the two ends agree by rule rather than
     * by an upstream cap holding today. The two fields are appended after every field that existed before, so none of
     * those moved.</p>
     */
    public static final class BeeMessage implements IMessage {

        private int window;
        private int type;
        private int tab;
        private int cooldown;
        private int status;
        private String[] species = new String[0];
        private long[] rates = new long[0];
        private boolean[] frozen = new boolean[0];
        private int[] selections = new int[0];
        private int[] alleles = new int[0];
        private String[] cross = new String[0];
        private int crossIndex;

        public BeeMessage() {}

        BeeMessage(int window, BeeSnapshot snapshot) {
            this.window = window;
            this.type = snapshot.type();
            this.tab = snapshot.tab();
            this.cooldown = snapshot.cooldown();
            this.status = snapshot.status();
            this.species = new String[MTEHatchBeePort.PE_SPECIES_ROWS];
            for (int row = 0; row < species.length; row++) {
                final String uid = snapshot.speciesUid(row);
                species[row] = uid == null ? "" : uid;
            }
            this.rates = new long[MTEHatchBeePort.PE_SPECIES_ROWS * 2];
            for (int row = 0; row < MTEHatchBeePort.PE_SPECIES_ROWS; row++) {
                rates[row * 2] = snapshot.rate(row, 0);
                rates[row * 2 + 1] = snapshot.rate(row, 1);
            }
            this.frozen = new boolean[MTEHatchBeePort.PE_SPECIES_ROWS];
            for (int row = 0; row < frozen.length; row++) frozen[row] = snapshot.frozen(row);
            this.selections = new int[MTEHatchBeePort.PE_ROW_COUNT];
            for (int row = 0; row < selections.length; row++) selections[row] = snapshot.selection(row);
            this.alleles = new int[MTEHatchBeePort.PE_ALLELE_ROWS];
            for (int row = 0; row < alleles.length; row++) alleles[row] = snapshot.allele(row);
            // 候选列表是这条消息里唯一变长的字段，所以它按自己的长度走；超长的那一头由 toBytes 的夹取兜住。
            this.cross = snapshot.crossResults();
            this.crossIndex = snapshot.crossIndex();
        }

        /** The decoded state; the client half hands it to the window it belongs to. */
        BeeSnapshot snapshot() {
            return new BeeSnapshot(species, rates, frozen, selections, alleles, type, tab, cooldown, status, cross,
                crossIndex);
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            window = buf.readInt();
            species = new String[MTEHatchBeePort.PE_SPECIES_ROWS];
            for (int row = 0; row < species.length; row++) species[row] = ByteBufUtils.readUTF8String(buf);
            rates = new long[MTEHatchBeePort.PE_SPECIES_ROWS * 2];
            for (int index = 0; index < rates.length; index++) rates[index] = buf.readLong();
            frozen = new boolean[MTEHatchBeePort.PE_SPECIES_ROWS];
            for (int row = 0; row < frozen.length; row++) frozen[row] = buf.readBoolean();
            selections = new int[MTEHatchBeePort.PE_ROW_COUNT];
            for (int row = 0; row < selections.length; row++) selections[row] = buf.readByte();
            // One short per picker, so "-1 = no pick" survives the wire as itself and not as 255.
            alleles = new int[MTEHatchBeePort.PE_ALLELE_ROWS];
            for (int row = 0; row < alleles.length; row++) alleles[row] = buf.readShort();
            type = buf.readByte();
            tab = buf.readByte();
            status = buf.readByte();
            cooldown = buf.readInt();
            // D14 的两个字段接在旧字段之后，旧字段一个字节都没动。计数先按固定上限 PE_CROSS_MAX 夹：线上读到的长度只决定
            // 读几条，不决定分配多大；越界或负数的计数一律按零条处理（本构建的发送端写不出这种数，未知的顺序却可能），
            // 于是坏的包最多少读它自己，流不会顺着它读到别的字段里去。
            int count = buf.readInt();
            if (count < 0 || count > MTEHatchBeePort.PE_CROSS_MAX) count = 0;
            cross = new String[count];
            for (int index = 0; index < count; index++) cross[index] = ByteBufUtils.readUTF8String(buf);
            crossIndex = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(window);
            for (String uid : species) ByteBufUtils.writeUTF8String(buf, uid == null ? "" : uid);
            for (long rate : rates) buf.writeLong(rate);
            for (boolean flag : frozen) buf.writeBoolean(flag);
            for (int selection : selections) buf.writeByte(selection);
            for (int allele : alleles) buf.writeShort(allele);
            buf.writeByte(type);
            buf.writeByte(tab);
            buf.writeByte(status);
            buf.writeInt(cooldown);
            // 计数先按固定上限夹过再写：读侧对超过 PE_CROSS_MAX 的长度一条都不读（见 fromBytes），发送侧于是只写得出它
            // 读得回的那么多条 - 两端按规则一致，而不是靠"快照早就截过了"这个当下的巧合。
            final int written = Math.min(cross.length, MTEHatchBeePort.PE_CROSS_MAX);
            buf.writeInt(written);
            for (int index = 0; index < written; index++) {
                ByteBufUtils.writeUTF8String(buf, cross[index] == null ? "" : cross[index]);
            }
            buf.writeInt(crossIndex);
        }
    }

    /**
     * Client half: hands the snapshot to the window it belongs to. The window id has to be this player's open container,
     * so a snapshot for a closed window lands nowhere - the same rule {@link FluidHandler} and {@link PageHandler} apply
     * in their own directions.
     */
    public static final class BeeHandler implements IMessageHandler<BeeMessage, IMessage> {

        @Override
        public IMessage onMessage(BeeMessage message, MessageContext ctx) {
            if (!ctx.side.isClient()) return null;
            final EntityPlayer player = Minecraft.getMinecraft().thePlayer;
            if (player == null || player.openContainer == null) return null;
            if (player.openContainer.windowId != message.window) return null;
            if (!(player.openContainer instanceof PEGTHatchPatternContainer)) return null;
            ((PEGTHatchPatternContainer) player.openContainer).pe$applyBeeSnapshot(message.snapshot());
            return null;
        }
    }

    // ---------------------------------------------------------------- the NYAR_TOUCH_NET row

    /**
     * Whether a {@link NyarPanelMessage} also carries the whitelist cells ({@code true}) or only the block's own row
     * ({@code false}). A frequency edit is answered with the row alone: the nine cells are a few hundred bytes that a
     * panel row has nowhere to put.
     */
    static final byte PE_NYAR_SCOPE_BLOCK = 0;
    /** See {@link #PE_NYAR_SCOPE_BLOCK}. */
    static final byte PE_NYAR_SCOPE_PAGE = 1;

    /** Cells one page carries: the filter's nine, which the page and this message both enumerate. */
    static final int PE_NYAR_CELLS = PeNyarFilter.PE_CELLS;

    /**
     * <b>Client to server: the frequency of the {@code NYAR_TOUCH_NET} row.</b> One int next to the block's coordinates -
     * the frequency itself is the whole payload, which is why this needs no operation byte and no page.
     *
     * <p><b>What the server does with it.</b> {@link NyarFreqHandler} resolves the block from the coordinates (never from
     * the packet), refuses a frequency below {@link PeNyarNet#PE_MIN_FREQ} - {@code 0} is the "not filled in" sentinel and
     * clamping it up to {@code 1} would silently switch a network on for a player who asked for none - and stores the
     * rest through {@link PeNyarNet#pe$clamp(int)}, so {@code 32768} is stored as {@code 32767} rather than refused. The
     * answer is a {@link NyarPanelMessage}, because the open packet has no field for a frequency.</p>
     */
    public static final class NyarFreqMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        /** The typed frequency as the client parsed it; the range is checked by the handler below. */
        private int freq;

        public NyarFreqMessage() {}

        NyarFreqMessage(int x, int y, int z, int freq) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.freq = freq;
        }

        /** Sends one frequency; does nothing while the channel is not up yet, like every other sender of this file. */
        public static void pe$send(int x, int y, int z, int freq) {
            if (pe$channel == null) return;
            pe$channel.sendToServer(new NyarFreqMessage(x, y, z, freq));
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            freq = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeInt(freq);
        }
    }

    /**
     * Server half of {@link NyarFreqMessage}. Everything runs on the server thread ({@link #pe$tasks}), because the handler
     * itself is called on the netty thread, and every check comes before the write: the block at those coordinates has to
     * carry the row at all ({@code pe$supportsRole}), the player has to be within reach ({@link #pe$host}), and the number
     * has to be one a pool can be keyed by.
     */
    public static final class NyarFreqHandler implements IMessageHandler<NyarFreqMessage, IMessage> {

        @Override
        public IMessage onMessage(NyarFreqMessage message, MessageContext ctx) {
            if (!ctx.side.isServer()) return null;
            final EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) return null;
            pe$tasks.add(() -> {
                final MTEHatchProjectEBase host = pe$host(player, message.x, message.y, message.z);
                if (host == null || !host.pe$supportsRole(HatchRole.NYAR_TOUCH_NET)) return;
                // Zero is the panel's <b>read</b>, not a write: the field is empty while the block has no frequency, so a
                // "0" here can only come from the one request the screen sends when it opens (see
                // PEGTHatchClient#pe$initOverview). It therefore answers and stores nothing.
                if (message.freq == 0) {
                    pe$sendNyarPanel(
                        player,
                        pe$nyarPanel(
                            message.x,
                            message.y,
                            message.z,
                            host.pe$nyarFreq(),
                            host.pe$nyarActive(),
                            false));
                    return;
                }
                // Below the floor is refused, not clamped: 0 is "this block belongs to no network yet", and turning that
                // into frequency 1 would join the block to an arbitrary private pool on the strength of a typo.
                if (message.freq < PeNyarNet.PE_MIN_FREQ) return;
                host.pe$setNyarFreq(PeNyarNet.pe$clamp(message.freq));
                // The row is drawn from this answer, so a clamped value comes back as what the block stored and never as
                // what was typed - the same rule the quantum fields follow.
                pe$sendNyarPanel(player, pe$nyarPanel(message.x, message.y, message.z, host.pe$nyarFreq(),
                    host.pe$nyarActive(), false));
            });
            return null;
        }
    }

    /**
     * <b>Server to client: the panel data of the row and of its whitelist page.</b> The frequency, whether the row is on
     * ({@link MTEHatchProjectEBase#pe$nyarActive()}), a bounded snapshot of the pool (how many kinds it holds and the total
     * amount of each) and - for the page scope - the nine items, nine fluids and their retention numbers.
     *
     * <p><b>Why a snapshot and not the pool's contents.</b> A pool is keyed by frequency and shared by every block on that
     * frequency, so what it holds is unbounded: it is the sum of whatever the whole group has left over after each
     * material's retention. A message that carried it would be as large as the group's storage. The page has nowhere to
     * print it either - it edits the whitelist, which is exactly nine items and nine fluids, so those are what travels and
     * the pool travels as its shape (kinds + totals).</p>
     */
    public static final class NyarPanelMessage implements IMessage {

        private int x;
        private int y;
        private int z;
        private byte scope;
        private boolean active;
        private int freq;
        private int itemKinds;
        private int fluidKinds;
        private BigInteger itemTotal;
        private BigInteger fluidTotal;
        int window;
        long session;
        private ItemStack[] items = new ItemStack[0];
        private FluidStack[] fluids = new FluidStack[0];
        private long[] keepItems = new long[0];
        private long[] keepFluids = new long[0];

        public NyarPanelMessage() {}

        NyarPanelMessage(int x, int y, int z, byte scope, boolean active, int freq, int itemKinds, int fluidKinds,
            BigInteger itemTotal, BigInteger fluidTotal, ItemStack[] items, FluidStack[] fluids, long[] keepItems,
            long[] keepFluids) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.scope = scope;
            this.active = active;
            this.freq = freq;
            this.itemKinds = itemKinds;
            this.fluidKinds = fluidKinds;
            this.itemTotal = itemTotal;
            this.fluidTotal = fluidTotal;
            this.items = items == null ? new ItemStack[0] : items;
            this.fluids = fluids == null ? new FluidStack[0] : fluids;
            this.keepItems = keepItems == null ? new long[0] : keepItems;
            this.keepFluids = keepFluids == null ? new long[0] : keepFluids;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
            scope = buf.readByte();
            active = buf.readBoolean();
            freq = buf.readInt();
            itemKinds = buf.readInt();
            fluidKinds = buf.readInt();
            itemTotal = PeNyarStockMessage.readTotal(buf);
            fluidTotal = PeNyarStockMessage.readTotal(buf);
            if (itemTotal == null || fluidTotal == null) return;
            if (scope != PE_NYAR_SCOPE_PAGE) {
                items = new ItemStack[0];
                fluids = new FluidStack[0];
                keepItems = new long[0];
                keepFluids = new long[0];
                return;
            }
            // The length travels, but only its own nine are read: a payload claiming more is not a page this build wrote,
            // and the cells beyond the filter's own are dropped instead of trusted (the rule BeeMessage applies to its
            // cross list).
            window = buf.readInt();
            session = buf.readLong();
            final int cells = Math.min(buf.readByte(), PE_NYAR_CELLS);
            items = new ItemStack[PE_NYAR_CELLS];
            fluids = new FluidStack[PE_NYAR_CELLS];
            keepItems = new long[PE_NYAR_CELLS];
            keepFluids = new long[PE_NYAR_CELLS];
            for (int i = 0; i < PE_NYAR_CELLS; i++) {
                if (i < cells) items[i] = ByteBufUtils.readItemStack(buf);
            }
            for (int i = 0; i < PE_NYAR_CELLS; i++) {
                if (i < cells) fluids[i] = pe$readFluid(buf);
            }
            for (int i = 0; i < PE_NYAR_CELLS; i++) {
                if (i < cells) keepItems[i] = buf.readLong();
            }
            for (int i = 0; i < PE_NYAR_CELLS; i++) {
                if (i < cells) keepFluids[i] = buf.readLong();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
            buf.writeByte(scope);
            buf.writeBoolean(active);
            buf.writeInt(freq);
            buf.writeInt(itemKinds);
            buf.writeInt(fluidKinds);
            PeNyarStockMessage.writeTotal(buf, itemTotal);
            PeNyarStockMessage.writeTotal(buf, fluidTotal);
            if (scope != PE_NYAR_SCOPE_PAGE) return;
            buf.writeInt(window);
            buf.writeLong(session);
            final int cells = Math.min(PE_NYAR_CELLS, Math.min(items.length, Math.min(fluids.length,
                Math.min(keepItems.length, keepFluids.length))));
            buf.writeByte(cells);
            for (int i = 0; i < cells; i++) ByteBufUtils.writeItemStack(buf, items[i]);
            for (int i = 0; i < cells; i++) pe$writeFluid(buf, fluids[i]);
            for (int i = 0; i < cells; i++) buf.writeLong(keepItems[i]);
            for (int i = 0; i < cells; i++) buf.writeLong(keepFluids[i]);
        }
    }

    /**
     * Client half: the row's own numbers go to the open role panel, the cells to the open whitelist page. Both are looked
     * up by identity - the coordinates have to be the ones this client has open - so a message for a closed window lands
     * nowhere, the rule {@link FluidHandler} and {@link BeeHandler} apply in their own directions.
     */
    public static final class NyarPanelHandler implements IMessageHandler<NyarPanelMessage, IMessage> {

        @Override
        public IMessage onMessage(NyarPanelMessage message, MessageContext ctx) {
            if (ctx.side.isClient() && message.itemTotal != null && message.fluidTotal != null) {
                Minecraft.getMinecraft().func_152344_a(() -> apply(message));
            }
            return null;
        }

        private static void apply(NyarPanelMessage message) {
            // The row is refreshed on every scope: a frequency edit is answered by exactly this message and the panel row
            // draws the number and the greyed pattern row from it.
            PEGTHatchClient.pe$applyNyar(message.x, message.y, message.z, message.active, message.freq);
            if (message.scope != PE_NYAR_SCOPE_PAGE) return;
            final EntityPlayer player = Minecraft.getMinecraft().thePlayer;
            if (player == null || !(player.openContainer instanceof PEGTHatchNyarFilterContainer)) return;
            final PEGTHatchNyarFilterContainer page = (PEGTHatchNyarFilterContainer) player.openContainer;
            if (page.windowId != message.window || !page.pe$isPageOf(message.x, message.y, message.z) || message.session == 0
                || (page.session != 0 && page.session != message.session)) return;
            page.session = message.session;
            page.pe$applyPanel(
                message.freq,
                message.active,
                message.items,
                message.fluids,
                message.keepItems,
                message.keepFluids,
                message.itemKinds,
                message.fluidKinds,
                message.itemTotal,
                message.fluidTotal);
        }
    }

    /**
     * Builds the panel data of one block: its frequency, whether the row is on, the pool's shape and - when
     * {@code cells} asks for it - the whitelist of that frequency. Called on the server thread only, from the two handlers
     * above and from the whitelist page's own handler.
     *
     * <p>{@code freq} is passed in rather than read from the block so the two callers that know better can say so: a
     * frequency edit asks for the frequency the block now stores, and an open page asks for the frequency it was opened
     * with - a page that followed a later edit would silently start editing another group's whitelist.</p>
     */
    static NyarPanelMessage pe$nyarPanel(int x, int y, int z, int freq, boolean active, boolean cells) {
        final PeNyarPool pool = freq <= 0 ? null : PeNyarNet.pe$pool(freq);
        final int itemKinds = pool == null ? 0 : pool.pe$kinds(false);
        final int fluidKinds = pool == null ? 0 : pool.pe$kinds(true);
        final BigInteger itemTotal = pool == null ? BigInteger.ZERO : pool.pe$total(false);
        final BigInteger fluidTotal = pool == null ? BigInteger.ZERO : pool.pe$total(true);
        if (!cells) {
            return new NyarPanelMessage(x, y, z, PE_NYAR_SCOPE_BLOCK, active, freq, itemKinds, fluidKinds, itemTotal,
                fluidTotal, null, null, null, null);
        }
        final PeNyarFilter filter = pool == null ? null : pool.pe$filter();
        final ItemStack[] items = new ItemStack[PE_NYAR_CELLS];
        final FluidStack[] fluids = new FluidStack[PE_NYAR_CELLS];
        final long[] keepItems = new long[PE_NYAR_CELLS];
        final long[] keepFluids = new long[PE_NYAR_CELLS];
        if (filter != null) {
            for (int i = 0; i < PE_NYAR_CELLS; i++) {
                final ItemStack item = filter.pe$item(i);
                items[i] = item == null ? null : item.copy();
                final FluidStack fluid = filter.pe$fluid(i);
                fluids[i] = fluid == null ? null : fluid.copy();
                keepItems[i] = filter.pe$keepItem(i);
                keepFluids[i] = filter.pe$keepFluid(i);
            }
        }
        return new NyarPanelMessage(x, y, z, PE_NYAR_SCOPE_PAGE, active, freq, itemKinds, fluidKinds, itemTotal,
            fluidTotal, items, fluids, keepItems, keepFluids);
    }

    /** Sends one panel message, if there is anything to send; {@code null} is the "no block here" answer. */
    static void pe$sendNyarPanel(EntityPlayerMP player, NyarPanelMessage message) {
        if (player == null || message == null || pe$channel == null) return;
        pe$channel.sendTo(message, player);
    }

    /**
     * <b>The whitelist page this player actually has open, or {@code null}.</b> The same three questions
     * {@link #pe$filterPage} asks, for the same reason: the container has to be this player's open one, its coordinates
     * have to be the ones the message names (so a hand built packet cannot edit a page through an unrelated window), and
     * its own {@code canInteractWith} has to still hold. On top of those, the frequency has to be the page's own: two
     * pages on two frequencies are two different whitelists.
     */
    static PEGTHatchNyarFilterContainer pe$nyarPage(EntityPlayerMP player, int x, int y, int z, int freq, int window) {
        if (player == null) return null;
        if (!(player.openContainer instanceof PEGTHatchNyarFilterContainer)) return null;
        final PEGTHatchNyarFilterContainer page = (PEGTHatchNyarFilterContainer) player.openContainer;
        if (page.windowId != window || !page.pe$isPageOf(x, y, z)) return null;
        // A message that names no frequency (below the floor) claims nothing and the page's own is used: the client's copy
        // of the block's NBT can be one packet older than the window, and the page is what decides which group is being
        // edited anyway. A message that does name one has to name this page's.
        if (freq >= PeNyarNet.PE_MIN_FREQ && page.pe$freq() != freq) return null;
        if (!page.canInteractWith(player)) return null;
        return page;
    }

    private static void pe$writeFluid(ByteBuf buf, FluidStack stack) {
        final NBTTagCompound tag = new NBTTagCompound();
        if (stack != null) stack.writeToNBT(tag);
        ByteBufUtils.writeTag(buf, tag);
    }

    private static FluidStack pe$readFluid(ByteBuf buf) {
        final NBTTagCompound tag = ByteBufUtils.readTag(buf);
        return tag == null ? null : FluidStack.loadFluidStackFromNBT(tag);
    }
}

