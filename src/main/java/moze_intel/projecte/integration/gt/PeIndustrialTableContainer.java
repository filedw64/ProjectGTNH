package moze_intel.projecte.integration.gt;

import java.math.BigInteger;
import java.util.Collections;
import java.util.Set;

import appeng.api.implementations.ICraftingPatternItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ICrafting;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * <b>工业转化桌窗口的容器：3 行 9 列的样板区 + 玩家背包。</b>样板区就是桌下那座仓室的端口
 * （{@link MTEHatchIndustrialPort}，本身就是 {@code IInventory}），所以这里不需要任何新的库存对象——
 * 这也正是不能复用 {@code TransmutationContainer} 的原因：那个容器整套由玩家数据 {@code TransmutationInventory} 驱动，
 * 背后没有方块库存可写。</p>
 *
 * <p><b>两边各建一份。</b>服务端那一份是权威，客户端那一份是同一个构造函数在客户端世界里的结果（
 * {@code PeIndustrialTable#server}/{@code #client}），所以槽位表的唯一来源是本类的构造函数，不需要同步协议。</p>
 *
 * <p><b>27 格怎么过到客户端：原版的 {@code S2FPacketSetSlot}，一条自定义包都不加。</b>容器槽位的同步与"它背后是不是
 * TileEntity"无关——{@code Container#detectAndSendChanges} 逐槽比 {@link Slot#getStack()}，变了就
 * {@code ICrafting#sendSlotContents}；客户端 {@code Container#putStackInSlot} 再写回同一格的
 * {@link IInventory#setInventorySlotContents}。<b>唯一的前提是两边都拿得到同一个端口对象</b>，而这件事由
 * {@code PeIndustrialTable#pe$patternArea} 保证：服务端 {@code host.pe$industrialPort()}，客户端也一样（端口是懒建的，
 * 客户端在开窗那一刻把同一座方块上的端口建出来）。{@code PEGTHatchPatternContainer} 的
 * {@code ContentSlot} 走的是同一条路（它的注释就写着"客户端的 S2FPacketSetSlot 也落在这里"），本类只是没有分页，
 * 所以槽号恒等于端口槽号。</p>
 *
 * <p><b>槽位表永远 27 + 36 格。</b>端口为 {@code null} 时这 27 格建在一个空库存上（见 {@link #PE_EMPTY}），而不是少加
 * 27 格：两边的槽号一旦不一致，第 27 格之后的每一个背包槽都会错位到另一个库存上去，那是玩家丢东西的最短路径。</p>
 */
public class PeIndustrialTableContainer extends Container {

    /** 一格的边长：与仓室每一页同一把尺子（{@code PEGTHatchPatternContainer} 的 {@code CELL}）。 */
    public static final int PE_CELL = 18;
    /** 样板区的列数与行数：与端口上的两个常量同源，改一处就是改两处。 */
    public static final int PE_COLUMNS = MTEHatchIndustrialPort.PE_PATTERN_COLUMNS;
    /** 样板区的行数。 */
    public static final int PE_ROWS = MTEHatchIndustrialPort.PE_PATTERN_ROWS;
    /** 样板区的格数，{@code 27}。 */
    public static final int PE_PATTERN_SLOTS = MTEHatchIndustrialPort.PE_PATTERN_SLOTS;
    /**
     * <b>样板区上方那条法阵带的高度：整张槽位表为它让出的那一段。</b>窗口顶部那条会转的炼金法阵
     * （{@code PeAlchemicalCircle}，半径 60 = 设计尺寸）从此常驻在标题横线与样板区之间，所以下面三个上边缘
     * 全部写成"原值 + 它"，而不是各写一个新数字。
     *
     * <p><b>为什么这个数住在容器里。</b>槽位坐标与窗口里的文字、槽井是同一张版式，却分住两个文件：容器摆格子、
     * GUI 画。两边各写一个 {@code 132} 迟早会差一像素，而一像素的差就是"点到的格子不是看到的那一格"。
     * 所以带高只留这一份，GUI 引这个常量去挪它那几行字，<b>谁都不许再写一个绝对高度</b>。</p>
     *
     * <p>{@value} 的来源：标题横线与第一口槽井之间原来只有 4px 的空隙（{@code 22 - 16 - 1}），加上它之后是
     * {@code 4 + 132 = 136px}，正中放得下 120px 的阵，上下各余 8px。</p>
     */
    public static final int PE_CIRCLE_BAND = 132;
    /** 样板区的左上角；窗口内 8px 边距，落在法阵带下面的那条空档上。 */
    public static final int PE_GRID_X = 8;
    /** 样板区的上边缘：原 {@code 22} 加上法阵带。 */
    public static final int PE_GRID_TOP = 22 + PE_CIRCLE_BAND;
    /** 玩家背包的左上角：与 {@code PeIndustrialTableGui#PE_Y} 是同一张版式，改一个必须改另一个。 */
    public static final int PE_INV_X = 8;
    /** 玩家背包第一行的上边缘（三行）：原 {@code 150} 加上法阵带。 */
    public static final int PE_INV_TOP = 150 + PE_CIRCLE_BAND;
    /** 快捷栏那一行的上边缘：原 {@code 208} 加上法阵带。 */
    public static final int PE_HOTBAR_TOP = 208 + PE_CIRCLE_BAND;

    /**
     * <b>进度条通道的编号。</b>本窗口只有三类窗口状态，全部走原版
     * {@code ICrafting#sendProgressBarUpdate}/{@link #updateProgressBar}（与 {@code CollectorMK1Container} 的太阳等级
     * 同一个手法，一条自定义包都不加）：
     *
     * <ul>
     * <li>{@link #PE_BAR_MULTIPLIER}：<b>倍数文本的头</b>，{@code data} 是十进制字符数；随后是 {@link #PE_BAR_CHUNKS}
     * 个 {@link #PE_BAR_MULTIPLIER_CHUNK} 号包，每包四位数字。值本身是 {@code BigInteger}（最高 {@code 10^30}，31 位），
     * 一个 int 装不下，所以按四位一块传——每块最大 9999，任何位宽的通道都放得下。</li>
     * <li>{@link #PE_BAR_FLAGS}：两个开关的位图（{@link #PE_FLAG_ORE_DICT} / {@link #PE_FLAG_MULTI_INPUT}）。</li>
     * </ul>
     *
     * <p>三者都是<b>服务端权威</b>：客户端只显示服务端推回来的那一份，从不自己算最终值。窗口里那个输入框是"草稿"，
     * 提交之后显示的仍是回显。</p>
     */
    public static final int PE_BAR_MULTIPLIER = 0;
    /** 倍数文本的第一块（四位数字）；合法的块号是 {@code PE_BAR_MULTIPLIER_CHUNK .. + PE_BAR_CHUNKS - 1}。 */
    public static final int PE_BAR_MULTIPLIER_CHUNK = 1;
    /** 一块四位、最多八块 = 32 位；十倍于 {@code 10^30} 的封顶，够用且定长。 */
    public static final int PE_BAR_CHUNKS = 8;
    /** 两个开关的位图。 */
    public static final int PE_BAR_FLAGS = PE_BAR_MULTIPLIER_CHUNK + PE_BAR_CHUNKS;
    /** 位图里的"矿典输入"位。 */
    public static final int PE_FLAG_ORE_DICT = 1;
    /** 位图里的"多重输入"位。 */
    public static final int PE_FLAG_MULTI_INPUT = 2;

    /** 玩家背包起始的 X / Y 由槽位表决定，见 {@code PEGTHatchPatternContainer} 的同一组常量。 */
    private final EntityPlayer pe$player;
    /** 27 格样板区：桌下那座仓室的端口，或者它还没建出来时的 {@code null}。 */
    private final IInventory pe$patterns;
    /** 开窗那一该的世界；{@link #canInteractWith} 用它确认玩家还在同一个世界里。 */
    private final World pe$world;
    /** 仓室的坐标（<b>不是</b>桌的坐标：桌是结构标记，入口是仓室）。 */
    private final int pe$x;
    private final int pe$y;
    private final int pe$z;
    /** 那座仓室；第一次问的时候解析，之后缓存。 */
    private MTEHatchProjectEBase pe$host;
    /**
     * 倍数文本的镜像：服务端每 tick 从端口抄一次，客户端由 {@link #updateProgressBar} 按四位一块拼回来。
     * <b>十进制文本</b>，不是"第几档"——倍数是玩家随便填的整数。
     */
    private String pe$multiplierText = MTEHatchIndustrialPort.PE_MULTIPLIER_DEFAULT.toString();
    /** 两个开关的镜像位图（服务端每 tick 抄一次，客户端由进度条通道写）。 */
    private int pe$flags = PE_FLAG_ORE_DICT | PE_FLAG_MULTI_INPUT;
    /** 客户端拼倍数文本的缓冲区：收到头之后一个块一个块接上去。 */
    private final StringBuilder pe$chunks = new StringBuilder(PE_BAR_CHUNKS * 4);
    /** 这一次要拼多少位；{@code -1} 表示还没有收到头。 */
    private int pe$chunkExpect = -1;

    public PeIndustrialTableContainer(EntityPlayer player, IInventory patterns, World world, int x, int y, int z) {
        this.pe$player = player;
        this.pe$patterns = patterns;
        this.pe$world = world;
        this.pe$x = x;
        this.pe$y = y;
        this.pe$z = z;
        final IInventory area = patterns == null ? PE_EMPTY : patterns;
        for (int row = 0; row < PE_ROWS; row++) {
            for (int column = 0; column < PE_COLUMNS; column++) {
                addSlotToContainer(
                    new PatternSlot(
                        area,
                        row * PE_COLUMNS + column,
                        PE_GRID_X + column * PE_CELL,
                        PE_GRID_TOP + row * PE_CELL));
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlotToContainer(
                    new Slot(player.inventory, 9 + row * 9 + column, PE_INV_X + column * PE_CELL,
                        PE_INV_TOP + row * PE_CELL));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlotToContainer(new Slot(player.inventory, column, PE_INV_X + column * PE_CELL, PE_HOTBAR_TOP));
        }
    }

    /** 27 格样板区背后的那个库存；端口没建出来时是 {@code null}（槽位表仍然 27 格，见 {@link #PE_EMPTY}）。 */
    public final IInventory pe$patterns() {
        return pe$patterns;
    }

    /** 那座仓室，或者 {@code null}（这不是那座方块、区块还没到）。客户端也解析得出来：这里读的是方块实例。 */
    public final MTEHatchProjectEBase pe$host() {
        if (pe$host == null && pe$world != null) pe$host = PEGTHatchGuiHandler.host(pe$world, pe$x, pe$y, pe$z);
        return pe$host;
    }

    /**
     * <b>放大倍数，窗口看见的就是这一个数。</b>服务端从端口抄，客户端由 {@link #updateProgressBar} 拼；两边读的都是这一句，
     * 所以输入框里的字与方块上的真实值不会各说各话。
     */
    public final String pe$multiplierText() {
        return pe$multiplierText;
    }

    /** 同一个数的数值形态（预制按钮的高亮判断用）；解析不出来时回缺省 {@code 10^18}。 */
    public final BigInteger pe$multiplierValue() {
        try {
            return new BigInteger(pe$multiplierText);
        } catch (NumberFormatException e) {
            return MTEHatchIndustrialPort.PE_MULTIPLIER_DEFAULT;
        }
    }

    /** 矿典输入开关的镜像。 */
    public final boolean pe$oreDictInput() {
        return (pe$flags & PE_FLAG_ORE_DICT) != 0;
    }

    /** 多重输入开关的镜像。 */
    public final boolean pe$multiInput() {
        return (pe$flags & PE_FLAG_MULTI_INPUT) != 0;
    }

    /** 新的窗口接进来时先给它一份当前值：否则它会一直显示缺省值，直到玩家第一次动手。 */
    @Override
    public void addCraftingToCrafters(ICrafting crafting) {
        super.addCraftingToCrafters(crafting);
        // 服务端先抄一次端口上的真值再发：读档读回来的那个数不一定就是缺省值。
        pe$multiplierText = pe$liveMultiplierText();
        pe$flags = pe$liveFlags();
        pe$pushMultiplier(crafting, pe$multiplierText);
        crafting.sendProgressBarUpdate(this, PE_BAR_FLAGS, pe$flags);
    }

    /** 服务端每 tick 一次：端口上的值变了就推给窗口里所有玩家（改的是服务端，客户端只读结果）。 */
    @Override
    public void detectAndSendChanges() {
        super.detectAndSendChanges();
        final String liveText = pe$liveMultiplierText();
        if (!liveText.equals(pe$multiplierText)) {
            pe$multiplierText = liveText;
            for (int i = 0; i < crafters.size(); i++) pe$pushMultiplier((ICrafting) crafters.get(i), liveText);
        }
        final int liveFlags = pe$liveFlags();
        if (liveFlags == pe$flags) return;
        pe$flags = liveFlags;
        for (int i = 0; i < crafters.size(); i++) {
            ((ICrafting) crafters.get(i)).sendProgressBarUpdate(this, PE_BAR_FLAGS, liveFlags);
        }
    }

    /** 把一串十进制数字推给一个窗口：先一个头（位数），再每四位一个块。只推这个数真正用到的块。 */
    private void pe$pushMultiplier(ICrafting crafting, String text) {
        if (crafting == null || text == null) return;
        crafting.sendProgressBarUpdate(this, PE_BAR_MULTIPLIER, text.length());
        final int chunks = (text.length() + 3) / 4;
        for (int i = 0; i < chunks && i < PE_BAR_CHUNKS; i++) {
            int value = 0;
            for (int digit = 0; digit < 4; digit++) {
                value *= 10;
                final int at = i * 4 + digit;
                if (at < text.length()) value += text.charAt(at) - '0';
            }
            crafting.sendProgressBarUpdate(this, PE_BAR_MULTIPLIER_CHUNK + i, value);
        }
    }

    /**
     * 客户端收到的那一格：头清空缓冲并记下位数，块按顺序接上去，接够位数就定稿；开关位图直接覆盖。
     * 顺序由同一条连接保证（原版的窗口数据包是同一个有序通道），所以不需要序号。
     */
    @Override
    @SideOnly(Side.CLIENT)
    public void updateProgressBar(int id, int data) {
        if (id == PE_BAR_MULTIPLIER) {
            pe$chunks.setLength(0);
            pe$chunkExpect = Math.max(0, Math.min(data, PE_BAR_CHUNKS * 4));
            return;
        }
        if (id >= PE_BAR_MULTIPLIER_CHUNK && id < PE_BAR_MULTIPLIER_CHUNK + PE_BAR_CHUNKS) {
            pe$chunks.append(pe$fourDigits(data));
            if (pe$chunkExpect >= 0 && pe$chunks.length() >= pe$chunkExpect) {
                pe$multiplierText = pe$chunks.substring(0, pe$chunkExpect);
                pe$chunkExpect = -1;
            }
            return;
        }
        if (id == PE_BAR_FLAGS) pe$flags = data;
    }

    /** 一个块固定四位（不足左补 0）；服务端按同样的四位切分，所以两边拼出来的是同一个数。 */
    private static String pe$fourDigits(int value) {
        final int clamped = Math.max(0, Math.min(9999, value));
        final char[] digits = new char[4];
        int rest = clamped;
        for (int i = 3; i >= 0; i--) {
            digits[i] = (char) ('0' + rest % 10);
            rest /= 10;
        }
        return new String(digits);
    }

    /** 方块的端口上那个倍数；客户端（或端口还没建）答镜像，服务端答权威。 */
    private String pe$liveMultiplierText() {
        if (pe$world == null || pe$world.isRemote) return pe$multiplierText;
        final MTEHatchProjectEBase host = pe$host();
        if (host == null) return pe$multiplierText;
        final MTEHatchIndustrialPort port = host.pe$industrialPortIfAny();
        return port == null ? pe$multiplierText : port.pe$multiplierText();
    }

    /** 端口上那两个开关；客户端答镜像，服务端答权威。 */
    private int pe$liveFlags() {
        if (pe$world == null || pe$world.isRemote) return pe$flags;
        final MTEHatchProjectEBase host = pe$host();
        if (host == null) return pe$flags;
        final MTEHatchIndustrialPort port = host.pe$industrialPortIfAny();
        if (port == null) return pe$flags;
        int flags = 0;
        if (port.pe$oreDictInput()) flags |= PE_FLAG_ORE_DICT;
        if (port.pe$multiInput()) flags |= PE_FLAG_MULTI_INPUT;
        return flags;
    }

    /**
     * <b>这座仓室本来能做的每一行</b>——仪式的镜头按它一行一行地碎掉（"这一步它真的失去了这些职能"）。
     *
     * <p>读的是方块自己的静态声明（{@code pe$supportedRoles}），不是"现在开着哪几行"：被拆掉的是这台机器<b>能</b>做的
     * 全部事情，还没开的那些也是一种失去。集合是 {@code EnumSet}，顺序就是角色面板的行序，所以镜头的顺序与面板一致，
     * 不需要另排一次。</p>
     */
    public final Set<HatchRole> pe$roles() {
        final MTEHatchProjectEBase host = pe$host();
        if (host == null) return Collections.emptySet();
        try {
            return host.pe$supportedRoles();
        } catch (Throwable t) {
            PEDiagnostics.note("pe.industrial.roles", t);
            return Collections.emptySet();
        }
    }

    /**
     * <b>窗口还开不开</b>：桌还在不在、玩家还在不在 8 格以内。工业态在这一刻已经结束了（桌被拆），所以这一句同时也是
     * "桌一拆窗口就关"。
     *
     * <p><b>客户端不拿 {@code pe$industrialMode()} 关窗。</b>那个缓存由服务端每秒刷新一次，客户端的方块实例要到一个
     * 整秒之后才跟上；拿它判会把刚开的窗口在第一秒里关掉。服务端那一侧才是权威，客户端只核对方块与距离。</p>
     */
    @Override
    public boolean canInteractWith(EntityPlayer player) {
        if (player == null || pe$patterns == null || pe$world == null) return false;
        if (player.worldObj != pe$world) return false;
        final MTEHatchProjectEBase host = pe$host();
        if (host == null) return false;
        if (!pe$world.isRemote && !host.pe$industrialMode()) return false;
        return player.getDistanceSq(pe$x + 0.5D, pe$y + 0.5D, pe$z + 0.5D) <= 64.0D;
    }

    /**
     * 玩家在窗口里 Shift 点一下：在样板区与背包之间搬。样板区只收编码样板，所以闸门与端口相同。
     *
     * <p>整段照 {@code PEGTHatchPatternContainer#transferStackInSlot} 的形状：背包那 36 格交给原版的合并，样板区那 27 格
     * 逐格问 {@link Slot#isItemValid} 再搬——原版的合并会跳过"已经有东西"的目标格，而样板区恰恰是"一格一张"的，
     * 所以那一段必须自己走一遍。</p>
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (!canInteractWith(player) || index < 0 || index >= inventorySlots.size()) return null;
        final Slot slot = (Slot) inventorySlots.get(index);
        if (slot == null || !slot.getHasStack()) return null;
        final ItemStack stack = slot.getStack();
        final ItemStack original = stack.copy();
        if (index < PE_PATTERN_SLOTS) {
            if (!mergeItemStack(stack, PE_PATTERN_SLOTS, inventorySlots.size(), true)) return null;
        } else {
            boolean moved = false;
            for (int i = 0; i < PE_PATTERN_SLOTS && stack.stackSize > 0; i++) {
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

    /**
     * 一格样板：<b>只收编码样板</b>。
     *
     * <p>闸门与端口那一句（{@code MTEHatchIndustrialPort#setInventorySlotContents}）是同一条谓词，但这一层不是重复而是
     * <b>必需</b>的：端口对不是样板的东西只能静默 {@code return}（它拿不回已经被取走的物品），而原版的放置路径会先把
     * 光标那叠减掉再写槽——少了这一句，玩家往格子里放一块石头，石头就没了。端口依旧是唯一写入方（AE2 的推入与存档
     * 直接写 {@code mInventory}，从不问槽位）。</p>
     */
    private static final class PatternSlot extends Slot {

        private PatternSlot(IInventory inventory, int index, int x, int y) {
            super(inventory, index, x, y);
        }

        @Override
        public boolean isItemValid(ItemStack stack) {
            // 空库存上的格子这一句再否一次：那 27 格只是为了让槽号对齐而在的，写进去的东西会当场消失
            // （原版的合并路径会把光标那叠清零），所以"这个位置没有端口"也要在这里说出来。
            return inventory != PE_EMPTY && stack != null && stack.getItem() instanceof ICraftingPatternItem;
        }
    }

    /**
     * 端口还没建出来时这 27 格读的那个库存：<b>永远空、什么都收不下</b>。它的存在只是为了让槽位表在两边恒为 27 格——
     * 槽号错位的代价（玩家背包里的东西被写进另一个库存）远大于开一个没有内容的窗口。
     */
    private static final IInventory PE_EMPTY = new IInventory() {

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
            return "pe.industrial.table.empty";
        }

        @Override
        public boolean hasCustomInventoryName() {
            return false;
        }

        @Override
        public int getInventoryStackLimit() {
            // 与 PEGTHatchPatternContainer#EMPTY 同一句、同一理由：占位库存永不持有物品，上限跟 InfiniStack 的
            // 容器口径走不影响任何可观察行为；Slot 读它之后还会与该叠自己的 getMaxStackSize() 取 min。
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
}
