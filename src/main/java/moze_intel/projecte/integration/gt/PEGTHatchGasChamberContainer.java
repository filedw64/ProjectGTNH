package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ICrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fluids.FluidStack;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * 角色 15（进气仓 / 集气仓）的<b>独立页面</b>：方块自己持有的那一格维度标记 + 只读读数台。
 *
 * <p><b>为什么是另一个容器，而不是 {@link PEGTHatchPatternContainer} 的一族。</b>那一族是"端口的槽表 + 可翻页的窗口"，
 * 每个格子都指向某个端口库存；这一页不是端口的窗口——那一格绑的是方块自己的 1 格适配器
 * （{@link PeDimensionMarkerSlot}，**不在** {@code mInventory} 里，PLAN §0.3 第 2 条），其余全是只读读数。硬塞进那张
 * 槽表会让一页既没有端口、又要为"不翻页/不换 kind"写一堆例外；独立一个 {@link Container} 反而只有这一格与 36 个玩家格。
 *
 * <p><b>标记格曾经挂在样板窗口的"常驻带"上，这一版搬回这里。</b>用户要求的入口是集气仓自己的页面：样板窗口回到加入
 * 这一格之前的形状（高度、按钮栏、翻页箭头与命中区一格不动）。门禁因此也不再放宽——样板窗口只认角色 1 的注册位与开关。
 *
 * <p><b>会话的生命周期照既有窗口的那一套写。</b>{@link #canInteractWith(EntityPlayer)} 与
 * {@code PEGTHatchPatternContainer#canInteractWith} 是同一条判据：底座方块实体在、世界没换、坐标上还是这同一个
 * {@link IGregTechTileEntity}、玩家在 8 格（64 平方格）内；{@link #slotClick} 在入口再问一次，所以方块被拆、玩家走远
 * 之后点不动任何一格。{@link #onContainerClosed(EntityPlayer)} 把方块标脏（标记适配器自己每次写入就
 * {@code markDirty}，这里补的是"关窗"这一下，与样板窗口关窗时给端口 {@code markDirty} 同一条规矩）。
 *
 * <p><b>存量怎么到客户端。</b>罐在端口里（{@code MTEHatchAirIntakePort} 的 {@code mFluid}），端口不是 tile，NBT 不过线；
 * 于是照本模组其它页面的写法走原版进度条：{@link #detectAndSendChanges()} 每拍读一次罐，变了就推两半 16 位，
 * 客户端只从 {@link #updateProgressBar(int, int)} 更新。容量/气路/维度都是方块的读数（描述包已有），不需要另发字段。
 *
 * <p><b>暗物质/红物质也开这一页。</b>{@code PEGTHatchGuiHandler#pe$dimensionMarkerInventory} 对没有这一格的方块答
 * {@code null}：那种页面上这一格一个 {@link Slot} 都不注册，只读读数照常显示——与三档方块共用一个窗口 id 并不矛盾。
 */
public final class PEGTHatchGasChamberContainer extends Container {

    /**
     * 这一页的"族"号。它不住在 {@link PEGTHatchPatternContainer} 的 {@code FAMILY_*} 序列里（那一串到 19 为止），
     * 所以取下一个空号 {@code 20}；它只服务于 {@code PEGTHatchGuiHandler#familyOf(int)} 与"这一个是哪一页"的日志，
     * 不被任何按 {@code family} 分支的样板容器读到。
     */
    public static final int FAMILY_GAS_CHAMBER = 20;

    /** 格子足迹与窗口边距，与样板窗口同一套 18px 网格（井 18px、描边 1px，见 {@code PEGTHatchPatternGui}）。 */
    private static final int CELL = 18;
    private static final int EDGE = 8;

    /**
     * 玩家背包的位置：9 列 × 18px = 162，居中于 240 宽的窗口（左右各 39）。行数 3 + 快捷栏 1，与样板窗口同一张表，
     * 所以玩家在两个窗口里找东西的习惯不变。中间留给读数与两行提示（提示在最长的语言下会折成两行）。
     */
    private static final int INV_X = 39;
    private static final int INV_TOP = 140;
    private static final int HOTBAR_TOP = INV_TOP + 58;

    /** 窗口尺寸：宽 240（与样板窗口相同的格区宽度），高 = 快捷栏下沿 + 8px 边距。 */
    private static final int WINDOW_WIDTH = INV_X * 2 + 9 * CELL;
    private static final int WINDOW_HEIGHT = HOTBAR_TOP + CELL + EDGE;

    /** 标记格在窗口里的位置：右上角，与左侧的读数行互不重叠（读数行按 {@link #pe$textWidth()} 裁宽）。 */
    private static final int MARKER_X = WINDOW_WIDTH - EDGE - CELL;
    private static final int MARKER_Y = 18;

    /**
     * 存量的两条进度条。一条 16 位（{@code S31PacketWindowProperty} 的载荷就是 {@code short}），而罐容量最大
     * 2,000,000,000 L，所以照样板窗口里角色 8 的锁定时间那样拆成低半与高半，读的时候按无符号掩码拼回去。
     */
    private static final int BAR_STOCK_LO = 0;
    private static final int BAR_STOCK_HI = 1;
    private static final int STOCK_LOW_MASK = 0xFFFF;

    private final MTEHatchProjectEBase host;
    private final int x;
    private final int y;
    private final int z;

    /**
     * 这一页的那一格，{@code null} = 这个方块没有这一格（暗/红物质）。它绑的是方块自己的 1 格适配器，不是
     * {@code mInventory} 的某一格。
     */
    private final PeDimensionMarkerSlot marker;

    /** 标记格在 {@code inventorySlots} 里的下标，没有这一格时 {@code -1}。 */
    private int markerSlotIndex = -1;

    /** 罐里的存量（L）。服务端每拍从端口读；客户端只从进度条更新，{@link #stockKnown} 之前显示"--"。 */
    private int stock;
    /** 这一侧知不知道存量：服务端打开即真，客户端等第一条进度条。 */
    private boolean stockKnown;
    /** 服务端最后推过的存量，用来"没变就不发包"；-1 让第一次 {@link #detectAndSendChanges()} 必推。 */
    private int sentStock = -1;

    public PEGTHatchGasChamberContainer(EntityPlayer player, MTEHatchProjectEBase host, int x, int y, int z) {
        this.host = host;
        this.x = x;
        this.y = y;
        this.z = z;
        // 标记格只对带这一格的方存在：三档里只有泛银河覆写 pe$dimensionMarkerSupported()（PLAN §0.3 第 2 条）。
        this.marker = PEGTHatchGuiHandler.pe$dimensionMarkerInventory(host);
        if (marker != null) {
            final Slot slot = new Slot(marker, PeDimensionMarkerSlot.PE_INDEX, MARKER_X, MARKER_Y) {

                /** 光标放下与 NEI 拖入的准入：与适配器自己那条判定是同一个答案。 */
                @Override
                public boolean isItemValid(ItemStack stack) {
                    return marker.isItemValidForSlot(PeDimensionMarkerSlot.PE_INDEX, stack);
                }
            };
            addSlotToContainer(slot);
            markerSlotIndex = slot.slotNumber;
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
        // 服务端在这一刻就把罐读进来，窗口第一帧就是真值；客户端没有端口可读，等 addCraftingToCrafters 那一推
        // （服务端侧的下一次 detectAndSendChanges）把两半发过来。-- 不会长时间显示：这是原版开窗那一拍就发的包。
        if (pe$serverSide()) {
            stock = pe$readStock();
            stockKnown = true;
        }
    }

    // ---------------------------------------------------------------- geometry, for the screen

    public int guiWidth() {
        return WINDOW_WIDTH;
    }

    public int guiHeight() {
        return WINDOW_HEIGHT;
    }

    /** 标记格的位置；没有这一格时调用方应先问 {@link #pe$markerShown()} 再画。 */
    public int markerX() {
        return MARKER_X;
    }

    public int markerY() {
        return MARKER_Y;
    }

    /** 这一页带不带那一格（只有泛银河带）。 */
    public boolean pe$markerShown() {
        return marker != null;
    }

    /** 读数行的左缘；与玩家背包同一列对齐，所以两页看起来是同一个窗口。 */
    public int textX() {
        return EDGE;
    }

    /** 读数行最宽能画多少：有标记格时给右上角那一格让出地方。 */
    public int pe$textWidth() {
        return marker == null ? WINDOW_WIDTH - 2 * EDGE : MARKER_X - EDGE - 6;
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

    /** 罐里的存量（L）；{@link #pe$stockKnown()} 为假时这个数没有意义。 */
    public int pe$stock() {
        return stock;
    }

    /** 客户端这一侧有没有收到过存量（第一条进度条之前画"--"，而不是画一个假的 0）。 */
    public boolean pe$stockKnown() {
        return stockKnown;
    }

    // ---------------------------------------------------------------- stock sync

    /** 服务端读罐：端口不在就没有存量。{@code getFluid()} 走 {@code getDrainableStack()}，不受角色开关的门禁影响。 */
    private int pe$readStock() {
        final MTEHatchAirIntakePort port = host == null ? null : host.pe$airIntakePortIfAny();
        if (port == null) return 0;
        final FluidStack held = port.getFluid();
        return held == null ? 0 : Math.max(0, held.amount);
    }

    private boolean pe$serverSide() {
        final IGregTechTileEntity base = host == null ? null : host.getBaseMetaTileEntity();
        return base != null && base.isServerSide();
    }

    /**
     * 窗口刚打开：存量的两半立刻推一次。{@code sentStock} <b>故意留在 -1</b>，于是下一次 {@link #detectAndSendChanges()}
     * 还会再推一遍：窗口换进来的那一拍客户端可能还没有这个容器（样板窗口的蜂巢快照注释里记着同一个坑），一包就丢；
     * 第二拍一定到，而之后再没变化就不发。多这一包换"第一帧就显示真存量"，值。
     */
    @Override
    public void addCraftingToCrafters(ICrafting listener) {
        super.addCraftingToCrafters(listener);
        final int now = pe$readStock();
        stock = now;
        stockKnown = true;
        listener.sendProgressBarUpdate(this, BAR_STOCK_LO, now & STOCK_LOW_MASK);
        listener.sendProgressBarUpdate(this, BAR_STOCK_HI, now >>> 16 & STOCK_LOW_MASK);
    }

    /** 服务端每拍：罐变了才推两半（原版进度条的载荷是 16 位，见 {@link #BAR_STOCK_LO}）。 */
    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        final int now = pe$readStock();
        if (now == sentStock) return;
        stock = now;
        stockKnown = true;
        for (Object crafter : crafters) {
            final ICrafting listener = (ICrafting) crafter;
            listener.sendProgressBarUpdate(this, BAR_STOCK_LO, now & STOCK_LOW_MASK);
            listener.sendProgressBarUpdate(this, BAR_STOCK_HI, now >>> 16 & STOCK_LOW_MASK);
        }
        sentStock = now;
    }

    /** 客户端：两半按无符号掩码拼回一个 int（高位那一半可能以负数 short 到达，掩掉之后就对了）。 */
    @Override
    public void updateProgressBar(int id, int value) {
        switch (id) {
            case BAR_STOCK_LO:
                stock = stock & ~STOCK_LOW_MASK | value & STOCK_LOW_MASK;
                stockKnown = true;
                break;
            case BAR_STOCK_HI:
                stock = stock & STOCK_LOW_MASK | (value & STOCK_LOW_MASK) << 16;
                stockKnown = true;
                break;
            default:
                break;
        }
    }

    // ---------------------------------------------------------------- the container

    /**
     * 玩家还能不能跟这一页交互：与 {@code PEGTHatchPatternContainer#canInteractWith} 同一条判据（底座在、世界没换、
     * 坐标上还是这同一个 MTE、8 格内）。页面对角色开关与结构注册位都不作要求——这一页是方块自己的读数台。
     */
    @Override
    public boolean canInteractWith(EntityPlayer checking) {
        if (host == null || checking == null) return false;
        final IGregTechTileEntity base = host.getBaseMetaTileEntity();
        if (base == null || base.getWorld() != checking.worldObj) return false;
        final TileEntity tile = base.getWorld()
            .getTileEntity(x, y, z);
        if (!(tile instanceof IGregTechTileEntity)) return false;
        if (((IGregTechTileEntity) tile).getMetaTileEntity() != host) return false;
        return checking.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) <= 64.0D;
    }

    /** 与样板窗口同一条：交互前再问一次 {@link #canInteractWith}，方块被拆/玩家走远之后点不动任何一格。 */
    @Override
    public ItemStack slotClick(int slot, int button, int mode, EntityPlayer clicking) {
        if (!canInteractWith(clicking)) return null;
        return super.slotClick(slot, button, mode, clicking);
    }

    /**
     * 关窗：标记适配器自己每次写入就 {@code markDirty}，这里补的是"这一页不再看它了"那一下——与样板窗口关窗时给
     * 每个用过的端口 {@code markDirty} 同一条规矩，方块下一次存档写出去的仍是同一份。
     */
    @Override
    public void onContainerClosed(EntityPlayer closing) {
        super.onContainerClosed(closing);
        if (host != null) host.markDirty();
    }

    /**
     * Shift+左键的两个方向。<b>标记格 → 背包</b>是整叠合并；<b>背包 → 标记格</b>只搬一枚，不经过
     * {@code Container#mergeItemStack}——1.7.10 的合并按源叠的 {@code getMaxStackSize()} 算数量再 {@code putStack}，
     * 而本格适配器只留 1 枚，直接合并会把一整叠 64 枚清零（样板窗口当年为同一格写过的规则，这里原样照做）。
     *
     * <p>玩家格之间的移动照旧交给原版：没有第二个内容槽，所以 Shift 点击非标记物品时本方法答 {@code null}，物品留在
     * 背包里（这是"这一页只有一个格子"的全部 Shift 语义）。</p>
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer clicking, int index) {
        if (!canInteractWith(clicking) || index < 0 || index >= inventorySlots.size()) return null;
        final Slot slot = (Slot) inventorySlots.get(index);
        if (slot == null || !slot.getHasStack()) return null;
        final ItemStack stack = slot.getStack();
        final ItemStack original = stack.copy();
        if (index == markerSlotIndex) {
            // 标记格 → 背包：终点是 36 个玩家格（标记格自己不在范围里）。
            if (!mergeItemStack(stack, markerSlotIndex + 1, inventorySlots.size(), true)) return null;
        } else {
            // 背包 → 标记格：只收维度标记，一次一枚，多出来的原样留在背包里。
            if (!pe$shiftIntoMarker(stack)) return null;
        }
        if (stack.stackSize == 0) slot.putStack(null);
        else slot.onSlotChanged();
        slot.onPickupFromSlot(clicking, stack);
        return original;
    }

    /**
     * 把玩家背格里的这一叠搬<b>一枚</b>进标记格；搬了答 {@code true}。
     *
     * <p>为什么不能交给原版合并：见 {@link #transferStackInSlot(EntityPlayer, int)}。格非空时不搬（容量恒为 1，同种
     * 标记也合并不了），非标记不搬——两者的答案都是"没动"，调用方据此返回 {@code null}。</p>
     */
    private boolean pe$shiftIntoMarker(ItemStack stack) {
        if (marker == null || stack == null || stack.stackSize <= 0) return false;
        if (!PeDimensionMarker.pe$isMarker(stack)) return false;
        if (marker.getStackInSlot(PeDimensionMarkerSlot.PE_INDEX) != null) return false;
        final ItemStack one = stack.copy();
        one.stackSize = 1;
        marker.setInventorySlotContents(PeDimensionMarkerSlot.PE_INDEX, one);
        stack.stackSize -= 1;
        return true;
    }
}
