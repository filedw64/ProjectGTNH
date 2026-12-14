package moze_intel.projecte.integration.gt;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ICrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * 角色 63 的<b>独立页面</b>：方块自己持有的那一格耗材槽（{@link PeOilFieldFuelSlot}）加一台只读读数台。三块仓室共用这一
 * 个容器与同一个窗口 id（{@code Constants.PEGT_OIL_FIELD_GUI}），页上的名字、耗材与范围由方块那一档决定。
 *
 * <p><b>为什么另起一个容器。</b>与角色 15 的集气仓页面同一个理由：{@link PEGTHatchPatternContainer} 是"端口槽表的窗口"，
 * 而这一页的格子绑的是方块自己的 1 格适配器（<b>不在</b> {@code mInventory} 里），其余全是只读读数。塞进那张槽表会让一页
 * 既没有端口、又要为"不翻页/不换 kind"写一堆例外；独立一个 {@link Container} 只有这一格与 36 个玩家格。
 *
 * <p><b>读数怎么到客户端。</b>方块的状态在服务端；照本模组其它页面的写法走原版进度条（{@code S31PacketWindowProperty}
 * 的载荷是 16 位），一次 {@link #detectAndSendChanges()} 只在值真变了时发包。三个字段：状态位（供能 / 有没有料）、
 * 上次结算的增量（拆两半）、距下一次结算的秒数。
 */
public final class PEGTHatchOilFieldContainer extends Container {

    /** 这一页的"族"号：与集气仓的 20 相邻，只服务于 {@code PEGTHatchGuiHandler#familyOf(int)} 与日志。 */
    public static final int FAMILY_OIL_FIELD = 21;

    /** 格子足迹与窗口边距，与集气仓页面同一套 18px 网格。 */
    private static final int CELL = 18;
    private static final int EDGE = 8;

    /** 玩家背包：9 列 × 18px 居中，行数 3 + 快捷栏 1，与集气仓页面同一张表。 */
    private static final int INV_X = 39;
    private static final int INV_TOP = 140;
    private static final int HOTBAR_TOP = INV_TOP + 58;

    /** 窗口尺寸：与集气仓页面同宽同高，两个窗口看起来是同一个方块开出来的。 */
    private static final int WINDOW_WIDTH = INV_X * 2 + 9 * CELL;
    private static final int WINDOW_HEIGHT = HOTBAR_TOP + CELL + EDGE;

    /** 耗材格：右上角，与左侧的读数行互不重叠。 */
    private static final int FUEL_X = WINDOW_WIDTH - EDGE - CELL;
    private static final int FUEL_Y = 18;

    /** 进度条编号：状态位、上次增量的低/高半、距下一次结算的秒数。 */
    private static final int BAR_STATE = 0;
    private static final int BAR_LAST_LO = 1;
    private static final int BAR_LAST_HI = 2;
    private static final int BAR_NEXT = 3;
    private static final int LOW_MASK = 0xFFFF;

    /** 状态位的两位：这一期有没有付过钱、槽里有没有料。 */
    public static final int PE_STATE_POWERED = 1;
    public static final int PE_STATE_FUELED = 2;

    private final MTEHatchProjectEBase host;
    private final int x;
    private final int y;
    private final int z;
    private final PeOilFieldFuelSlot fuel;

    /** 服务端算好的三个读数；客户端只从进度条更新。 */
    private int state;
    private int lastBoost;
    private int secondsToNext;
    /** 服务端最后推过的值，"没变就不发包"。{@code -1} 让第一次 {@link #detectAndSendChanges()} 必推。 */
    private int sentState = -1;
    private int sentLast = Integer.MIN_VALUE;
    private int sentNext = -1;

    public PEGTHatchOilFieldContainer(EntityPlayer player, MTEHatchProjectEBase host, int x, int y, int z) {
        this.host = host;
        this.x = x;
        this.y = y;
        this.z = z;
        this.fuel = new PeOilFieldFuelSlot(host);
        addSlotToContainer(new Slot(fuel, PeOilFieldFuelSlot.PE_INDEX, FUEL_X, FUEL_Y));
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(
                    new Slot(player.inventory, 9 + row * 9 + col, INV_X + col * CELL, INV_TOP + row * CELL));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(player.inventory, col, INV_X + col * CELL, HOTBAR_TOP));
        }
        if (pe$serverSide()) pe$refresh();
    }

    // ---------------------------------------------------------------- geometry, for the screen

    public int guiWidth() {
        return WINDOW_WIDTH;
    }

    public int guiHeight() {
        return WINDOW_HEIGHT;
    }

    public int fuelX() {
        return FUEL_X;
    }

    public int fuelY() {
        return FUEL_Y;
    }

    /** 读数行的左缘：与玩家背包同一列对齐。 */
    public int textX() {
        return EDGE;
    }

    /**
     * 玩家背包第一行的上缘。页面用它画"背包与正文之间那条分隔线"——<b>不能从窗口高度反推</b>：
     * {@code guiHeight() - 58} 算出来是 166，正压在背包第二行上（实机第一次就画歪了），而背包的位置是这张表说了算的。
     */
    public int pe$invTop() {
        return INV_TOP;
    }

    /** 读数行最宽能画多少：给右上角那一格让出地方。 */
    public int pe$textWidth() {
        return FUEL_X - EDGE - 6;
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

    /** 状态位，{@link #PE_STATE_POWERED} 与 {@link #PE_STATE_FUELED} 的组合。 */
    public int pe$state() {
        return state;
    }

    /** 上一次结算把整个范围抬高了多少升。 */
    public int pe$lastBoost() {
        return lastBoost;
    }

    /** 距下一次结算还有几秒（{@code 0} = 就在下一刻）。 */
    public int pe$secondsToNext() {
        return secondsToNext;
    }

    public boolean pe$powered() {
        return (state & PE_STATE_POWERED) != 0;
    }

    public boolean pe$fueled() {
        return (state & PE_STATE_FUELED) != 0;
    }

    // ---------------------------------------------------------------- sync

    private boolean pe$serverSide() {
        final IGregTechTileEntity base = host == null ? null : host.getBaseMetaTileEntity();
        return base != null && base.isServerSide();
    }

    /** 服务端把三个读数从方块上读一遍（方块自己的答案，不是这一侧缓存的东西）。 */
    private void pe$refresh() {
        final World world = host.getBaseMetaTileEntity().getWorld();
        int next = 0;
        if (host.pe$oilFieldPowered(world)) next |= PE_STATE_POWERED;
        if (MTEHatchProjectEBase.pe$isOilFieldFuel(host.pe$oilFieldFuel(), host.pe$oilFieldTier())) {
            next |= PE_STATE_FUELED;
        }
        state = next;
        lastBoost = host.pe$oilFieldLastBoost();
        secondsToNext = host.pe$oilFieldSecondsToNext(world);
    }

    @Override
    public void addCraftingToCrafters(ICrafting listener) {
        super.addCraftingToCrafters(listener);
        pe$refresh();
        listener.sendProgressBarUpdate(this, BAR_STATE, state);
        listener.sendProgressBarUpdate(this, BAR_LAST_LO, lastBoost & LOW_MASK);
        listener.sendProgressBarUpdate(this, BAR_LAST_HI, lastBoost >>> 16 & LOW_MASK);
        listener.sendProgressBarUpdate(this, BAR_NEXT, secondsToNext);
        sentState = -1;
        sentLast = Integer.MIN_VALUE;
        sentNext = -1;
    }

    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        pe$refresh();
        if (state != sentState) {
            sentState = state;
            for (Object crafter : crafters) {
                ((ICrafting) crafter).sendProgressBarUpdate(this, BAR_STATE, state);
            }
        }
        if (lastBoost != sentLast) {
            sentLast = lastBoost;
            for (Object crafter : crafters) {
                ((ICrafting) crafter).sendProgressBarUpdate(this, BAR_LAST_LO, lastBoost & LOW_MASK);
                ((ICrafting) crafter).sendProgressBarUpdate(this, BAR_LAST_HI, lastBoost >>> 16 & LOW_MASK);
            }
        }
        if (secondsToNext != sentNext) {
            sentNext = secondsToNext;
            for (Object crafter : crafters) {
                ((ICrafting) crafter).sendProgressBarUpdate(this, BAR_NEXT, secondsToNext);
            }
        }
    }

    @Override
    public void updateProgressBar(int id, int data) {
        switch (id) {
            case BAR_STATE:
                state = data;
                break;
            case BAR_LAST_LO:
                lastBoost = lastBoost & 0xFFFF0000 | data & LOW_MASK;
                break;
            case BAR_LAST_HI:
                lastBoost = lastBoost & LOW_MASK | (data & LOW_MASK) << 16;
                break;
            case BAR_NEXT:
                secondsToNext = data;
                break;
            default:
                break;
        }
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        if (host == null || player == null) return false;
        final IGregTechTileEntity base = host.getBaseMetaTileEntity();
        if (base == null || base.getWorld() != player.worldObj) return false;
        return player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) <= 64.0D;
    }

    /**
     * Shift+点击：耗材格与玩家背包之间整叠搬运。两条方向都只搬一个格，与集气仓页面同一套写法；不相干的位返回
     * 超类的答案，所以玩家背包内部的 Shift 交换仍由原版处理。
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        final Slot slot = index >= 0 && index < inventorySlots.size() ? (Slot) inventorySlots.get(index) : null;
        if (slot == null || !slot.getHasStack()) return null;
        final ItemStack stack = slot.getStack();
        final ItemStack original = stack.copy();
        if (index == PeOilFieldFuelSlot.PE_INDEX) {
            if (!mergeItemStack(stack, 1, inventorySlots.size(), true)) return null;
        } else if (!mergeItemStack(stack, PeOilFieldFuelSlot.PE_INDEX, PeOilFieldFuelSlot.PE_INDEX + 1, false)) {
            return null;
        }
        if (stack.stackSize == 0) slot.putStack(null);
        else slot.onSlotChanged();
        return original;
    }

    @Override
    public void onContainerClosed(EntityPlayer player) {
        super.onContainerClosed(player);
        // 那一格是方块的长住槽：关窗不收、不掉、不还（PeOilFieldFuelSlot#getStackInSlotOnClosing 答 null 的同一个规矩）。
        host.markDirty();
    }
}
