package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ICrafting;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * <b>一个目标的筛选页</b>：物品页 3x3、流体页 3x3、每页一个三态模式按钮，外加玩家背包。
 *
 * <p><b>为什么是另一个容器，而不是 {@link PEGTHatchPatternContainer} 的一族。</b>那一族是"某个端口的槽表 + 可翻页的窗口"，
 * 每个格子都指向某个端口的库存；这一页的九格不是任何端口的库存——它们指向<b>发送方那个目标条目里的筛选区</b>
 * （{@link PeWirelessFilter}，住在 {@code MTEHatchProjectEBase} 上），其余是只读标签。硬塞进那张槽表会让一页既没有端口、
 * 又要为"不翻页/不换 kind"写一堆例外。形状上照抄 {@link PEGTHatchGasChamberContainer}：自带 container 的独立页，自己
 * 的槽表、自己的 36 个玩家格、自己的关窗收尾。</p>
 *
 * <p><b>两个标签页怎么到客户端，而一个新网络包都不加。</b>页号住在<b>容器</b>里，服务端用原版进度条
 * （{@link #BAR_PAGE}）推给客户端；九格 {@link Slot} 在两边都注册、下标两边一致，于是格子内容走原版
 * {@code Container#detectAndSendChanges} 的槽位同步。<b>页号一变，同一个 {@link Slot} 的 {@code getStack()} 就换成另一
 * 页那九格里的一格</b>——槽位表没变、点击包不会错位，这正是"GUI 服务端/客户端必须构建出同一份槽位表"这条契约的用法。</p>
 *
 * <p><b>为什么九格是"幽灵格"。</b>筛选标的是"这一型"，不是一叠材料：玩家把物品放进去只应该留下一个标记，不该被扣掉。
 * 于是九格<b>不走原版槽位点击</b>：页面自己在 {@code mouseClicked} 里命中九格的矩形并发一条
 * {@code PE_OP_WIRELESS_FILTER_CELL}，服务端在 {@link #pe$applyCell(int, EntityPlayer)} 里读光标栈并落进筛选区（照抄
 * role 29「存储输入总成」流体区那一套：GUI 自己命中矩形、服务端取 {@code inventory.getItemStack()}、解析写在
 * {@link PeWirelessFilter#pe$mark(byte, int, ItemStack)}）。光标上有东西就记下这一型（<b>不动光标</b>：标记是复制，玩家
 * 手里的东西原样留着），手上空着就清空这一格。原版的搬运、Shift 合并、数字键换位一律不参与这九格，因为这三个手势
 * 连点击包都不会发出。流体格里的东西交给 {@link PeWirelessFilter#pe$fluidForMarker(ItemStack)}——display、AE2FC 流体
 * 包、{@code IFluidContainerItem}、GT/IC2 单元四种来源，单元因此也能标。</p>
 *
 * <p><b>模式按钮与九格点击都走 {@link PEGTHatchNetwork#sendOp}，不开第二个包。</b>那个通道本来就在传
 * "方块坐标 + 角色下标 + 一个 op + 一个 int"，本页四个操作全部塞得进：{@code PE_OP_WIRELESS_FILTER_PAGE}（{@code value}
 * = 页号）、{@code PE_OP_WIRELESS_FILTER_MODE}（{@code value} = 目标下标 | 通道 | 模式）、{@code PE_OP_WIRELESS_FILTER_CELL}
 * （{@code value = 通道 << 4 | 格号}，见 {@link #pe$applyCell(int, EntityPlayer)}）、{@code PE_OP_WIRELESS_SEND_REMOVE}
 * （{@code value} = 目标下标，由页面上的"解除"按钮发出）。见
 * {@link MTEHatchProjectEBase} 的消费端所在处 {@code PEGTHatchNetwork.RoleHandler}。反过来，服务端把页号与两个模式用进度条推回来，客户端一个字节都
 * 不自己缓存——这与集气仓那一页把气路模式交给描述包的做法是同一条规矩。</p>
 *
 * <p><b>窗口开在发送方身上，不是目标身上。</b>筛选区属于发送方（用户的要求：目标被移除时它的筛选随之消失，而目标可以是
 * 别人的箱子，没有地方存我们的 NBT），所以 {@code openGui} 的坐标是那台暗物质仓室的坐标，
 * 目标下标编码在窗口 id 的低位（{@link moze_intel.projecte.utils.Constants#PEGT_WIRELESS_FILTER_GUI} {@code + index}）。这也让两边的槽表来源只有
 * 一个：坐标上那个方块。</p>
 */
public final class PEGTHatchWirelessFilterContainer extends Container {

    /**
     * 这一页的"族"号。它不住在 {@link PEGTHatchPatternContainer} 的 {@code FAMILY_*} 序列里（那一串到 19 为止，
     * 集气仓占了 20），所以顺次取 {@code 21}；它只服务于 {@code PEGTHatchGuiHandler#familyOf(int)} 与日志，不被任何按
     * {@code family} 分支的样板容器读到。
     */
    public static final int FAMILY_WIRELESS_FILTER = 21;

    /** 九格足迹与窗口网格，与 {@link PEGTHatchGasChamberContainer} 同一套 18px（井 18px、描边 1px）。 */
    private static final int CELL = 18;
    private static final int EDGE = 8;

    /** 标题行，然后是两个标签页：页签条在标题下面，两个页签等宽。 */
    private static final int TITLE_TOP = 6;
    private static final int TITLE_HEIGHT = 10;
    private static final int TAB_TOP = TITLE_TOP + TITLE_HEIGHT + 2;
    private static final int TAB_HEIGHT = 14;
    private static final int TAB_GAP = 4;
    private static final int TAB_WIDTH = (240 - 2 * EDGE - TAB_GAP) / 2;

    /** 3x3 的左上角：整块居中。 */
    private static final int GRID_X = (240 - 3 * CELL) / 2;
    private static final int GRID_TOP = TAB_TOP + TAB_HEIGHT + 6;

    /** 模式按钮：九格下面一整条。 */
    private static final int MODE_TOP = GRID_TOP + 3 * CELL + 6;
    private static final int MODE_HEIGHT = 20;

    /** 玩家背包，与集气仓那一页同一张表（9 列居中、3 行 + 快捷栏）。 */
    private static final int INV_X = 39;
    private static final int INV_TOP = MODE_TOP + MODE_HEIGHT + 8;
    private static final int HOTBAR_TOP = INV_TOP + 58;

    private static final int WINDOW_WIDTH = 240;
    private static final int WINDOW_HEIGHT = HOTBAR_TOP + CELL + EDGE;

    /** 页号：0 物品、1 流体。 */
    public static final byte PE_PAGE_ITEMS = 0;
    public static final byte PE_PAGE_FLUIDS = 1;

    /** 进度条：页号、物品模式、流体模式。三条都是小整数，原版 {@code short} 载荷足够。 */
    private static final int BAR_PAGE = 0;
    private static final int BAR_ITEM_MODE = 1;
    private static final int BAR_FLUID_MODE = 2;

    private final MTEHatchProjectEBase host;
    private final int x;
    private final int y;
    private final int z;
    /** 这一页编辑的是哪一个目标（0..{@code PE_WIRELESS_MAX_TARGETS - 1}）。 */
    private final int target;
    /**
     * 那一份筛选区。服务端拿到的是方块上真的那一份；客户端在方块 NBT 还没到（或已过期）时会得到一个本地空的一份，
     * 于是九格永远有东西可读可写——显示的真值始终来自服务端的槽位同步，本地这份只是落点。
     */
    private final PeWirelessFilter filter;
    /** 九格在 {@code inventorySlots} 里的起始下标（它们永远是前九个）。 */
    private static final int SLOT_BASE = 0;

    /** 当前页。服务端是权威，客户端只从 {@link #updateProgressBar} 更新。 */
    private byte page = PE_PAGE_ITEMS;
    /** 服务端最后推过的页号，{@code -1} 让第一次 {@link #detectAndSendChanges} 必推。 */
    private int sentPage = -1;
    /** 物品/流体两页各自的模式（服务端从筛选区读，客户端从进度条读）。 */
    private byte itemMode = PeWirelessSplit.MODE_WHITELIST;
    private byte fluidMode = PeWirelessSplit.MODE_WHITELIST;
    private int sentItemMode = -1;
    private int sentFluidMode = -1;

    public PEGTHatchWirelessFilterContainer(EntityPlayer player, MTEHatchProjectEBase host, int x, int y, int z,
        int target) {
        this.host = host;
        this.x = x;
        this.y = y;
        this.z = z;
        this.target = target;
        final PeWirelessFilter found = host == null ? null : host.pe$wirelessFilter(target);
        this.filter = found == null ? new PeWirelessFilter() : found;
        if (pe$serverSide()) {
            this.itemMode = filter.pe$itemMode();
            this.fluidMode = filter.pe$fluidMode();
        }
        final IInventory grid = new PeFilterGrid();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                addSlotToContainer(
                    new Slot(grid, row * 3 + col, GRID_X + col * CELL, GRID_TOP + row * CELL) {

                        /**
                         * <b>幽灵格：两条理由都要求它恒答 {@code false}，而不是恒答 {@code true}。</b>
                         *
                         * <p><b>(1) 原版那几条写入路径必须在这里关掉。</b>标记是复制，不是一叠材料：{@code slotClick} 的放置与交换
                         * 分支会往这里塞一叠、{@code mergeItemStack} 的填充步会往这里并一叠，只要准入为真它们就会真的写进来（顺带扣
                         * 掉玩家手里的东西）。与 role 29/41 的幽灵格同一条规矩——见 {@link PEGTHatchPatternContainer} 里
                         * 「Role 3 answers false in both directions」那段：声明本身不需要这道闸，它是点击处理器通过端口自己的
                         * 方法装进去的，从不由原版放置。本页的写入同理，只有两条路，都不经过原版（见 {@link #slotClick}）。</p>
                         *
                         * <p><b>(2) 答 {@code false} 才让 NEI 的拖放派发走到本模组的处理器。</b>NEI 在初始化期注册了一个<b>全局</b>
                         * 拖放处理器 {@code codechicken.nei.recipe.CheatItemHandler}（由 {@code codechicken.nei.api.GuiInfo} 在
                         * NEI 加载期注册），而它整段行为的入口条件就是这一格答不答 true：</p>
                         *
                         * <pre>{@code
                         * if (overSlot != null && overSlot.isItemValid(draggedStack) && NEIClientUtils.getHeldItem() == null) {
                         *     if (NEIClientConfig.canCheatItem(draggedStack)) { ...作弊塞入...; return true; }  // 吃掉拖放
                         *     else { draggedStack.stackSize = 0; }                                            // 清零后 return false
                         * }
                         * }</pre>
                         *
                         * <p>准入恒真时两种模式都到不了 {@link PeNeiFilterDropBridge}：作弊模式开，它先把这一叠塞进格子并
                         * {@code return true}，{@code GuiInfo.guiHandlers} 的遍历到此为止；作弊模式关，它把 {@code draggedStack.stackSize}
                         * 清成 {@code 0}，并据此把拖来的那一叠判成空。而它注册在 NEI 初始化期、本模组的桥在打开页面时才注册，遍历顺序
                         * 永远在它后面——于是唯一能让派发跨过它的办法，就是让这一格不满足它的入口条件。见
                         * {@link PeNeiFilterDropBridge} 与 {@link PeNeiFilterDropMessage}。</p>
                         */
                        @Override
                        public boolean isItemValid(ItemStack stack) {
                            return false;
                        }
                    });
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(
                    new Slot(player.inventory, 9 + row * 9 + col, INV_X + col * CELL, INV_TOP + row * CELL));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(player.inventory, col, INV_X + col * CELL, HOTBAR_TOP));
        }
    }

    // ---------------------------------------------------------------- geometry, for the screen

    public int guiWidth() {
        return WINDOW_WIDTH;
    }

    public int guiHeight() {
        return WINDOW_HEIGHT;
    }

    public int titleY() {
        return TITLE_TOP;
    }

    public int tabX(int index) {
        return EDGE + index * (TAB_WIDTH + TAB_GAP);
    }

    public int tabY() {
        return TAB_TOP;
    }

    public int tabWidth() {
        return TAB_WIDTH;
    }

    public int tabHeight() {
        return TAB_HEIGHT;
    }

    public int gridX() {
        return GRID_X;
    }

    public int gridTop() {
        return GRID_TOP;
    }

    /**
     * 第 {@code cell} 格井的左上角（窗口内坐标）——<b>页面自己命中九格用的就是这一对数</b>，与
     * {@code addSlotToContainer} 注册那九个 {@code Slot} 时用的是同一个表达式，于是"画出来的格子"和"点得到的格子"按构造
     * 是同一个矩形。照抄 role 29 的做法：{@code mouseClicked} 自己算矩形，不靠 {@code Slot} 的点击包。
     */
    public int pe$cellX(int cell) {
        return GRID_X + (cell % 3) * CELL;
    }

    /** 见 {@link #pe$cellX(int)}。 */
    public int pe$cellY(int cell) {
        return GRID_TOP + (cell / 3) * CELL;
    }

    /** 一格井的边长；命中矩形与井一样大（{@code 18}），相邻两格之间没有缝。 */
    public int pe$cellSide() {
        return CELL;
    }

    public int modeTop() {
        return MODE_TOP;
    }

    public int modeHeight() {
        return MODE_HEIGHT;
    }

    public int edge() {
        return EDGE;
    }

    public MTEHatchProjectEBase host() {
        return host;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** 这一页编辑的是哪个目标。 */
    public int target() {
        return target;
    }

    public byte page() {
        return page;
    }

    /** 当前页的模式（页与模式都是服务端的答案，客户端只读）。 */
    public byte mode() {
        return page == PE_PAGE_FLUIDS ? fluidMode : itemMode;
    }

    public byte itemMode() {
        return itemMode;
    }

    public byte fluidMode() {
        return fluidMode;
    }

    public boolean pe$fluidPage() {
        return page == PE_PAGE_FLUIDS;
    }

    /**
     * 换页。<b>服务端</b>调用（{@link PEGTHatchNetwork.RoleHandler} 里那个 op 的落点）——客户端只从进度条跟进，所以两边
     * 的 {@link Slot} 一定指向同一页，点击包的槽位下标也一定一致。
     */
    public void pe$setPage(int next) {
        final byte clamped = (byte) (next == PE_PAGE_FLUIDS ? PE_PAGE_FLUIDS : PE_PAGE_ITEMS);
        if (clamped == page) return;
        page = clamped;
    }

    public void pe$setMode(byte channel, int mode) {
        final byte clamped = PeWirelessSplit.pe$clampMode(mode);
        if (channel == PeWirelessFilter.PE_CHANNEL_FLUIDS) fluidMode = clamped;
        else itemMode = clamped;
    }

    // ---------------------------------------------------------------- the ghost grid

    /**
     * 九格的库存面：只回答"这一页这一格现在要显示什么 / 记下了什么"。写由 {@link #pe$applyMark(byte, int, ItemStack)} 决定（其上游是页面发来的 op，见
     * {@link #pe$applyCell(int, EntityPlayer)}），读由原版槽位同步与
     * 渲染决定。
     */
    private final class PeFilterGrid implements IInventory {

        @Override
        public int getSizeInventory() {
            return PeWirelessFilter.PE_CELLS;
        }

        @Override
        public ItemStack getStackInSlot(int index) {
            // 流体格显示的是<b>现算</b>出来的 FluidDisplay：筛选区里只有 FluidStack（见 PeWirelessFilter#pe$fluidDisplay）。
            return page == PE_PAGE_FLUIDS ? filter.pe$fluidDisplay(index) : filter.pe$item(index);
        }

        /**
         * 客户端只会经由原版 {@code S2FPacketSetSlot} 走到这里（服务端推来的真值），服务端的写入走
         * {@link #pe$applyMark(byte, int, EntityPlayer)}。两条都落进同一份筛选区，于是"看到的"和"记下的"永远是一个东西。
         * 流体那一路推过来的正是 {@code PeWirelessFilter#pe$fluidDisplay} 算出来的 display 栈，{@code pe$setFluid} 把它
         * 解析回同一个 {@code FluidStack}。
         */
        @Override
        public ItemStack decrStackSize(int index, int count) {
            return null;
        }

        @Override
        public ItemStack getStackInSlotOnClosing(int index) {
            return null;
        }

        @Override
        public void setInventorySlotContents(int index, ItemStack stack) {
            if (page == PE_PAGE_FLUIDS) {
                if (stack == null) filter.pe$clearFluid(index);
                else filter.pe$setFluid(index, stack);
            } else {
                filter.pe$setItem(index, stack);
            }
        }

        @Override
        public String getInventoryName() {
            return "pe.wireless.filter";
        }

        @Override
        public boolean hasCustomInventoryName() {
            return false;
        }

        @Override
        public int getInventoryStackLimit() {
            return 1;
        }

        @Override
        public void markDirty() {
            if (host != null) host.markDirty();
        }

        @Override
        public boolean isUseableByPlayer(EntityPlayer player) {
            return canInteractWith(player);
        }

        @Override
        public void openInventory() {}

        @Override
        public void closeInventory() {}

        @Override
        public boolean isItemValidForSlot(int index, ItemStack stack) {
            return true;
        }
    }

    // ---------------------------------------------------------------- sync

    private boolean pe$serverSide() {
        final IGregTechTileEntity base = host == null ? null : host.getBaseMetaTileEntity();
        return base != null && base.isServerSide();
    }

    /**
     * 窗口刚打开：三条进度条立刻推一次。{@code sentX} 故意留在 -1，于是下一次 {@link #detectAndSendChanges()} 还会再推
     * 一遍——窗口换进来的那一拍客户端可能还没有这个容器（集气仓那一页的注释里记着同一个坑），一包就丢；第二拍一定到。
     */
    @Override
    public void addCraftingToCrafters(ICrafting listener) {
        super.addCraftingToCrafters(listener);
        if (host != null) {
            itemMode = host.pe$filterMode(target, PeWirelessFilter.PE_CHANNEL_ITEMS, itemMode);
            fluidMode = host.pe$filterMode(target, PeWirelessFilter.PE_CHANNEL_FLUIDS, fluidMode);
        }
        listener.sendProgressBarUpdate(this, BAR_PAGE, page);
        listener.sendProgressBarUpdate(this, BAR_ITEM_MODE, itemMode);
        listener.sendProgressBarUpdate(this, BAR_FLUID_MODE, fluidMode);
    }

    /**
     * 服务端每拍：页号或两个模式变了才推（三个都是小整数，一条进度条一个）。
     *
     * <p><b>页号必须在 {@code super.detectAndSendChanges()} <em>之前</em>推。</b>顺序在这里是语义：九格 {@link Slot}
     * 读的是"当前页"的那一批，页号一变，同一个 {@code Slot} 的 {@code getStack()} 就换成另一页的九格。原版那一步会把
     * "服务端现在的九格"发包给客户端；如果页号的包在它<b>之后</b>，客户端会先把新页的九个值写进旧页的九格
     * （{@code S2FPacketSetSlot} 落到旧页），再翻页——翻过去以后看到的是被覆盖过的旧页，而真正的旧页值已经没了。先翻
     * 页再灌值，两边始终在同一页上。</p>
     */
    @Override
    public void detectAndSendChanges() {
        if (host != null) {
            itemMode = host.pe$filterMode(target, PeWirelessFilter.PE_CHANNEL_ITEMS, itemMode);
            fluidMode = host.pe$filterMode(target, PeWirelessFilter.PE_CHANNEL_FLUIDS, fluidMode);
        }
        if (page != sentPage || itemMode != sentItemMode || fluidMode != sentFluidMode) {
            for (Object crafter : crafters) {
                final ICrafting listener = (ICrafting) crafter;
                if (page != sentPage) listener.sendProgressBarUpdate(this, BAR_PAGE, page);
                if (itemMode != sentItemMode) listener.sendProgressBarUpdate(this, BAR_ITEM_MODE, itemMode);
                if (fluidMode != sentFluidMode) listener.sendProgressBarUpdate(this, BAR_FLUID_MODE, fluidMode);
            }
            sentPage = page;
            sentItemMode = itemMode;
            sentFluidMode = fluidMode;
        }
        super.detectAndSendChanges();
    }

    @Override
    public void updateProgressBar(int id, int value) {
        switch (id) {
            case BAR_PAGE:
                page = (byte) (value == PE_PAGE_FLUIDS ? PE_PAGE_FLUIDS : PE_PAGE_ITEMS);
                break;
            case BAR_ITEM_MODE:
                itemMode = PeWirelessSplit.pe$clampMode(value);
                break;
            case BAR_FLUID_MODE:
                fluidMode = PeWirelessSplit.pe$clampMode(value);
                break;
            default:
                break;
        }
    }

    // ---------------------------------------------------------------- the container

    /**
     * 玩家还能不能跟这一页交互：底座方块实体在、坐标上还是这同一个 MTE，并且玩家<b>在发送方或目标其中一个的 8 格内</b>。
     *
     * <p>为什么是"或"：窗口开在发送方身上（筛选区在那儿），而玩家是站在<b>目标</b>旁边按的左键——无线发送的两端本来
     * 就可以隔很远。只问发送方会把"站在目标旁边改它的筛选"这条唯一的入口关掉；只问目标则会让"方块被拆了"这件事查不到。
     * 两头都问才是这一页的完整判据。</p>
     */
    @Override
    public boolean canInteractWith(EntityPlayer checking) {
        if (host == null || checking == null) return false;
        final IGregTechTileEntity base = host.getBaseMetaTileEntity();
        if (base == null) return false;
        final TileEntity tile = base.getWorld()
            .getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity)) return false;
        if (((IGregTechTileEntity) tile).getMetaTileEntity() != host) return false;
        if (checking.worldObj == base.getWorld()
            && checking.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) <= 64.0D) {
            return true;
        }
        final int targetDim = host.pe$wirelessTargetDim(target);
        if (targetDim != checking.worldObj.provider.dimensionId) return false;
        final int tx = host.pe$wirelessTargetX(target);
        final int ty = host.pe$wirelessTargetY(target);
        final int tz = host.pe$wirelessTargetZ(target);
        return checking.getDistanceSq(tx + 0.5D, ty + 0.5D, tz + 0.5D) <= 64.0D;
    }

    /**
     * 九格是幽灵格，这里<b>什么都不改状态</b>：吞掉点击并答 {@code null}，标记与玩家手里/光标上的东西都原样留着。
     * 过滤器格以外的点击原样交给原版。
     *
     * <p><b>写一格只有两条路，都不在这里。</b>一条是页面自己发的 op（{@code PE_OP_WIRELESS_FILTER_CELL} →
     * {@link #pe$applyCell(int, EntityPlayer)}，光标栈在那里读），另一条是 NEI 拖放的消息（{@link PeNeiFilterDropMessage}
     * 的服务端那半 → {@link #pe$applyMark(byte, int, ItemStack)}）。两条都落在 {@link PeWirelessFilter#pe$mark} 上。</p>
     *
     * <p><b>为什么原来那条"读光标栈兜底"被删掉了。</b>它读 {@code clicking.inventory.getItemStack()}，而那两半都不
     * 需要它：<b>NEI 拖放期间光标栈是 {@code null}</b>（拖的是面板上的幽灵，不是玩家手上的东西），这一臂于是会把
     * <b>刚刚标好的那一格清空</b>——页面为拖放调了 {@code super.mouseClicked}，NEI 派发成功后原版仍可能把这个点击当
     * 一次普通槽位点击发到服务端，正好踩中这条；而没有拖放的普通点击又已经由页面的 op 写过了，这一臂只是把同一格
     * 重复写一次（读的还是同一个光标栈）。两条路都不需要它，留着只多一个能改动状态的入口。</p>
     */
    @Override
    public ItemStack slotClick(int slotId, int button, int mode, EntityPlayer clicking) {
        if (!canInteractWith(clicking)) return null;
        if (slotId >= SLOT_BASE && slotId < SLOT_BASE + PeWirelessFilter.PE_CELLS) {
            // 吞掉：不改标记、不动光标、不扣物品。写一格见上面两个入口。
            return null;
        }
        return super.slotClick(slotId, button, mode, clicking);
    }

    /**
     * <b>鼠标点击九格的服务端落点。</b>页面 {@code PEGTHatchWirelessFilterGui#mouseClicked} 自己命中了哪一格就发一条
     * {@code PE_OP_WIRELESS_FILTER_CELL}（{@code value = 通道 << 4 | 格号}），{@link PEGTHatchNetwork.RoleHandler} 认下这
     * 条 op 后调到这里，<b>光标栈在这里读</b>——客户端一个字节的标记内容都不发，与 role 29 的流体格同一条规矩。
     *
     * <p><b>为什么通道从包里来、不是从 {@link #page} 来。</b>页号是进度条给的，客户端与服务端之间有半拍的空档；把通道
     * 一起发过来，玩家点的那一刻看到的是哪一页就写哪一页，页号竞态改不了落点。两个字段都要过范围检查。</p>
     */
    public boolean pe$applyCell(int value, EntityPlayer clicking) {
        if (clicking == null || clicking.worldObj == null || clicking.worldObj.isRemote) return false;
        // 两个字段都是<b>掩码出来</b>的：通道只剩一位（必然 0 或 1），格号 0..15 里只有 0..8 是真的格子，其余一律拒绝。
        final byte channel = (byte) ((value >> 4) & 0x1);
        final int cell = value & 0xF;
        if (cell < 0 || cell >= PeWirelessFilter.PE_CELLS) return false;
        return pe$applyMark(channel, cell, clicking);
    }

    /**
     * <b>写一格标记——鼠标点击与 NEI 拖拽共用的那一个函数。</b>光标栈那一半在这里取（{@code null} = 手上空着 = 清空这一
     * 格），真正的写与解析是 {@link PeWirelessFilter#pe$mark(byte, int, ItemStack)}（流体四种来源的解析在那里）。
     * {@link PeNeiFilterDropMessage} 的服务端那半带着拖来的那一叠调下面那个重载，于是两条手势落在同一处。
     *
     * <p>只在服务端改状态：客户端那九格由原版 {@code S2FPacketSetSlot} 推过来（服务端的改动会在
     * {@code detectAndSendChanges} 里被发现），所以不存在两边各写一半的可能。</p>
     */
    public boolean pe$applyMark(byte channel, int cell, EntityPlayer clicking) {
        if (clicking == null || clicking.inventory == null) return false;
        if (clicking.worldObj != null && clicking.worldObj.isRemote) return false;
        return pe$applyMark(channel, cell, clicking.inventory.getItemStack());
    }

    /** 见 {@link #pe$applyMark(byte, int, EntityPlayer)}：{@code mark == null} 表示清空这一格。 */
    public boolean pe$applyMark(byte channel, int cell, ItemStack mark) {
        final boolean changed = filter.pe$mark(channel, cell, mark);
        if (changed && host != null) host.markDirty();
        return changed;
    }

    /**
     * 九格不参加 Shift 搬运：标记既不该被搬走，也不该因为一次 Shift 点击被扣掉玩家背包里的东西。背包格之间的移动原样
     * 交给原版（九格自己那一臂在 {@link #slotClick} 里，页面根本不发这个包）。
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer clicking, int index) {
        if (!canInteractWith(clicking)) return null;
        if (index >= SLOT_BASE && index < SLOT_BASE + PeWirelessFilter.PE_CELLS) return null;
        return super.transferStackInSlot(clicking, index);
    }

    /** 关窗：筛选区每次写入就 {@code markDirty}，这里补的是"这一页不再看它了"那一下，与集气仓那一页同一条规矩。 */
    @Override
    public void onContainerClosed(EntityPlayer closing) {
        super.onContainerClosed(closing);
        if (host != null) host.markDirty();
    }
}
