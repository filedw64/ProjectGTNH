package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * 角色 15（进气仓）的<b>维度标记格</b>：一个只有一格的 {@link IInventory} 适配器，由 {@link MTEHatchProjectEBase}
 * 持有，<b>不在</b> {@code mInventory} 数组里。
 *
 * <p><b>为什么必须搬出来（PLAN §0.3 第 2 条）。</b>B1 曾把标记放在泛银河方块库存的末格（{@code PE_SLOTS + 1}）。
 * 核对 GT 5.09.51.482 源码后这条走不通：{@code MTEMultiBlockBase#getItemOutputSlots}（{@code MTEMultiBlockBase.java:2670}
 * 附近）遍历 {@code getSizeInventory()} <b>不看</b> {@code isValidSlot}，{@code MTEHatchOutputBus#storePartial} 同样遍历
 * {@code mInventory.length}——库存多一格就会被主机算成"多一份输出空间"（结构并行上限、空保房间都跟着变），机器的产物与
 * 我们的回收产物还可能落进标记格里。所以标记改成方块自己的 1 格库存：玩家窗口里照常是真 {@code Slot}（能放能取、支持
 * NEI 拖入），GT 的账目看不见它。</p>
 *
 * <p><b>代价，以及谁负责补（已补完）。</b>持久化不再走 {@code mInventory}：{@link MTEHatchProjectEBase#saveNBTData} /
 * {@code loadNBTData} 用 {@code peDimensionMarker} 这个键自己存（同 {@code NBT_BIOSPHERE_ITEM} 的写法）。
 * 拆方块的掉落同样要自己写（GT 只丢 {@code mInventory}）：那一半在
 * {@link MTEHatchProjectEBase#onBlockDestroyed()} 的 {@code pe$dropDimensionMarkerOnBreak()} 里（掉一份副本、然后清格）。</p>
 *
 * <p><b>本类只做三件事，别的都不做。</b>持有一叠物品、把准入判定交给 {@link PeDimensionMarker#pe$isMarker(ItemStack)}、
 * 把 {@code markDirty()} 转给宿主方块（{@link MTEHatchProjectEBase}, 也就是那个 MTE——GT 的底座方块实体才是存档
 * 的拥有者），并在服务端推一次描述包。<b>没有</b>自己的 NBT、<b>没有</b>自己的 tick、<b>没有</b>第二个注册表。</p>
 *
 * <p><b>客户端那一半怎么拿到这一叠。</b>两条通道各管一块屏幕，都不需要新包：<b>集气仓页面</b>里那个真 {@code Slot}
 * （{@link PEGTHatchGasChamberContainer} 注册的唯一一格，绑的就是本对象）走原版 {@code Container#detectAndSendChanges}
 * 的槽位同步；角色面板（{@code PE_PANE_AIR_INTAKE}）没有槽位，走方块自己的描述包——{@code getDescriptionData} /
 * {@code onDescriptionPacket} 与存档共用 {@code pe$writeDimensionMarker}/{@code pe$readDimensionMarker} 一对方法。
 * 触发点就是本类的 {@link #markDirty()}。页面里 Shift+左键的两个方向由
 * {@link PEGTHatchGasChamberContainer#transferStackInSlot(EntityPlayer, int)} 处理；光标左键、右键半组、滚轮交换与原版
 * 槽位语义完全相同。没碰过这一格的方块存出来/发出去的标签与上一版逐字节相同，缺键读回来就是空槽（R9 的规矩）。</p>
 */
public class PeDimensionMarkerSlot implements IInventory {

    /** 这一格永远只有一格；写成常量是为了让 {@link #getSizeInventory()} 的答案与下标 0 一起被引用。 */
    public static final int PE_SIZE = 1;

    /** 唯一的格子下标。调用方（容器、方块）都从这里取，免得"0"这个字面量散落各处。 */
    public static final int PE_INDEX = 0;

    /** 这一格最多一叠几枚：标记是"方向牌"而不是材料，一枚就够，堆一叠只会让窗口看起来像仓库。 */
    public static final int PE_STACK_LIMIT = 1;

    /**
     * 这一格里的唯一一叠物品，{@code null} = 空槽。直接持有而不是转发给某个数组：本类自己就是那一格。
     *
     * <p>只有 {@link #getStackInSlot(int)} / {@link #setInventorySlotContents(int, ItemStack)} /
     * {@link #decrStackSize(int, int)} 与基类的存档路径会读写它。</p>
     */
    private ItemStack pe$marker;

    /** 这一格挂在哪个方块上：{@code markDirty()} 要转给它，{@link #isUseableByPlayer(EntityPlayer)} 也要问它的底座。 */
    private final MTEHatchProjectEBase pe$host;

    /**
     * @param host 拥有这一格的那个方块；不能为 {@code null}（基类字段初始化时传的是 {@code this}）
     */
    public PeDimensionMarkerSlot(MTEHatchProjectEBase host) {
        this.pe$host = host;
    }

    // ---------------------------------------------------------------- 库存面

    /** 一格。GT 的库存遍历永远看不到本对象，所以这个数只服务于窗口那一侧的 {@code Slot}。 */
    @Override
    public int getSizeInventory() {
        return PE_SIZE;
    }

    /** 只有下标 {@link #PE_INDEX} 有内容；别的下标不抛异常，答空（{@code Slot} 不会问，但手写调用可能问）。 */
    @Override
    public ItemStack getStackInSlot(int index) {
        return index == PE_INDEX ? pe$marker : null;
    }

    /**
     * 从这一格里拿走至多 {@code count} 枚；拿空了答 {@code null}。
     *
     * <p>返回值语义照 1.7.10 的 {@link IInventory}：<b>被拿走的</b>那一叠（可能是原叠本身），而不是"留在格里的"。
     * 本格的上限是 {@link #PE_STACK_LIMIT}（1），所以 {@code count >= 1} 的结果只有"拿走整叠"与"拿走 1"两种。</p>
     */
    @Override
    public ItemStack decrStackSize(int index, int count) {
        if (index != PE_INDEX || pe$marker == null || count <= 0) return null;
        if (pe$marker.stackSize <= count) {
            final ItemStack taken = pe$marker;
            pe$marker = null;
            markDirty();
            return taken;
        }
        final ItemStack taken = pe$marker.splitStack(count);
        markDirty();
        return taken;
    }

    /**
     * 关窗时的"整叠取走"路径：1.7.10 的容器在窗口关闭时对每个 {@code Slot} 问一次。
     *
     * <p>这里<b>不</b>清空：{@code getStackInSlotOnClosing} 的契约是"把这一叠交出去"（玩家背包那一侧才决定放到
     * 哪里），而标记格的语义是"放进方块就一直在方块里"。所以与 {@link #getStackInSlot(int)} 等价——真正的取出
     * 走 {@link #decrStackSize(int, int)}（{@code Slot#onPickupFromSlot} 那条路）。</p>
     */
    @Override
    public ItemStack getStackInSlotOnClosing(int index) {
        return getStackInSlot(index);
    }

    /**
     * 写入这一格：空叠 = 清空；否则存<b>一份副本</b>（数量夹到 {@link #PE_STACK_LIMIT}），并转 {@code markDirty()}。
     *
     * <p>为什么复制而不是直接持有传入的叠：{@code Slot#putStack} 与读档都会把调用方自己的对象递进来，直接持有会让
     * 两处共用一个 {@code stackSize}（GT 的库存写入同一个坑，见 {@code CommonMetaTileEntity} 的 {@code mInventory}
     * 处理）。复制一份也就顺手把"读档读到 64 枚标记"收拾成 1 枚；窗口里的 {@code Slot#getSlotStackLimit()} 读的也是
     * {@link #getInventoryStackLimit()}（1），所以光标左键只会一枚一枚地放。</p>
     */
    @Override
    public void setInventorySlotContents(int index, ItemStack stack) {
        if (index != PE_INDEX) return;
        if (stack == null || stack.getItem() == null || stack.stackSize <= 0) {
            pe$marker = null;
        } else {
            pe$marker = stack.copy();
            pe$marker.stackSize = Math.min(PE_STACK_LIMIT, pe$marker.stackSize);
        }
        markDirty();
    }

    /** 一格一枚。窗口的 {@code Slot} 按这个数限制一次能放几枚。 */
    @Override
    public int getInventoryStackLimit() {
        return PE_STACK_LIMIT;
    }

    /**
     * 准入判定：<b>只收维度标记</b>（{@link PeDimensionMarker#pe$isMarker(ItemStack)}，只用 {@code instanceof}，
     * 不触发维度解析，所以每帧被问也不会抛）。
     *
     * <p>这是本类存在的第二个理由：B1 把这个判定写在方块的 {@code isItemValidForSlot} 里，是因为当时标记占着
     * {@code mInventory} 的一格；标记搬出来之后，那个覆写就跟着搬到了这里（方块那一侧的两处覆写已按 §0.3 回退）。
     * 容器那一侧的真 {@code Slot} 在创建时把 {@code isItemValid} 转给本方法，所以光标放下、NEI 拖入与滚轮交换
     * 都走同一条准入。</p>
     */
    @Override
    public boolean isItemValidForSlot(int index, ItemStack stack) {
        return index == PE_INDEX && PeDimensionMarker.pe$isMarker(stack);
    }

    // ---------------------------------------------------------------- 方块的钩子

    /** 没有可供窗口显示的专名：窗口画的是方块的标题，不是这一格的。 */
    @Override
    public String getInventoryName() {
        return "pe.dimension_marker";
    }

    /** 永远没有自定义名，理由同上。 */
    @Override
    public boolean hasCustomInventoryName() {
        return false;
    }

    /**
     * 唯一的"我改了"出口：转给宿主方块，并在服务端推一次描述包。
     *
     * <p>方块自己是 MTE，底座方块实体（{@code CommonBaseMetaTileEntity}）才是存档的拥有者——{
     * {@code markDirty()} 打到 MTE 上，GT 才会把这块 tile 标脏并在下一次存档写出去。</p>
     *
     * <p><b>为什么还要 {@code issueTileUpdate()}。</b>角色 15 的面板（{@code PE_PANE_AIR_INTAKE}）要印标记名与"当前产出"，
     * 而它读的是客户端这一侧的方块、也就是描述包里的那一份（{@code MTEHatchProjectEBase#pe$writeDimensionMarker}）。
     * 集气仓页面里的真 {@code Slot} 由原版槽位同步推送，可那不覆盖面板——面板与页面是两块屏幕，永远不会同时开着。少了
     * 这一行，玩家放完标记、关掉页面、再打开面板，看到的是上一枚标记。客户端那一侧同样的调用在 {@code isServerSide()}
     * 处就停了，所以不会出现"客户端发包给服务端"的回环。</p>
     */
    @Override
    public void markDirty() {
        if (pe$host == null) return;
        pe$host.markDirty();
        final IGregTechTileEntity base = pe$host.getBaseMetaTileEntity();
        if (base != null && base.isServerSide()) base.issueTileUpdate();
    }

    /**
     * 玩家还能不能开这个格：底座方块实体存在，且玩家仍在 GT 自己的 8 格（64 平方格）交互距离内。
     *
     * <p>与 {@code MTEHatch}/{@code MTEMultiBlockBase} 的同名判定同一个数字，所以窗口不会因为"方块还在但玩家走远了"
     * 而允许一次越界写入。</p>
     */
    @Override
    public boolean isUseableByPlayer(EntityPlayer player) {
        if (pe$host == null || player == null) return false;
        final IGregTechTileEntity base = pe$host.getBaseMetaTileEntity();
        if (base == null) return false;
        return player.getDistanceSq(
            base.getXCoord() + 0.5D,
            base.getYCoord() + 0.5D,
            base.getZCoord() + 0.5D) <= 64.0D;
    }

    /** 一格库存没有"打开"这件事要做（没有 {@code Container} 级别的 tick）。 */
    @Override
    public void openInventory() {}

    /** 同上，关闭也没有副作用：标记留在方块里。 */
    @Override
    public void closeInventory() {}
}
