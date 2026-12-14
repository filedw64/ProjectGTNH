package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import cpw.mods.fml.common.Loader;
import gregtech.api.util.GTUtility;

/**
 * <b>一个目标的筛选区</b>：物品页 9 格、流体页 9 格，两页各有自己的三态模式（白名单 / 黑名单 / 不过滤，默认白名单）。
 *
 * <p><b>它挂在发送方（暗物质仓室）上，不属于目标容器。</b>用户的原话是"每个目标一份筛选"，而目标可以是任何容器——一个
 * 别人的箱子没有地方存我们的 NBT，而发送方本来就是存档的拥有者。于是筛选区按<b>目标下标</b>存在
 * {@link MTEHatchProjectEBase#pe$wirelessFilter(int)} 里：目标被移除时它那一份筛选随之消失（数组项前移），绑定时新建一份
 * 默认筛选。这也正是"筛选区随目标消失"这条要求的唯一实现方式。</p>
 *
 * <p><b>物品与流体彻底分离。</b>两个数组（{@link #pe$items} / {@link #pe$fluidMarkers}）与两个模式字节互不相干：可以给物品
 * 开黑名单而给流体开白名单。流体按 {@link FluidStack} 的<b>流体类型</b>判定，不算 NBT——同一流体的不同温度/同位素变体
 * 在筛选上是一回事，这与"玩家标的是一桶什么"的直觉一致。</p>
 *
 * <p><b>三态语义（{@link PeWirelessSplit}）</b>：白名单空着 = 什么都不发；黑名单空着 = 全发；不过滤 = 全发。放行的
 * 判定只有 {@link PeWirelessSplit#pe$allows(int, boolean)} 一处，本类只负责回答"标过没有"。</p>
 *
 * <p><b>流体格存的就是 {@link FluidStack}，与"存储输入总成"（{@link MTEHatchStockingInputPort#pe$declareFluid}）同形状。</b>
 * 那是本工程里唯一已经跑通的流体标记链路，所以这里<b>照抄</b>它的三件事：往里写的是 {@code copyAmount(1, sample)}（只记
 * 流体类型，不记一叠）、读出来的是副本（{@link #pe$fluidMarker(int)}）、存档是 {@code {slot, fluid}} 的复合格。
 * <b>图标不存</b>：格子要显示的那个 FluidDisplay 在渲染时用 {@link GTUtility#getFluidDisplayStack(FluidStack, boolean)}
 * 现算（{@link #pe$fluidDisplay(int)}），于是"用 FluidDisplay 表示"这件事只发生在显示这一层，存档里只有流体本身。</p>
 *
 * <p><b>什么算一个流体标记：{@link #pe$fluidForMarker(ItemStack)} 一处回答，四个来源依次尝试</b>——FluidDisplay（NEI
 * 流体页拖出来的、也是本页格子渲染出来的那种）、AE2FC 的两种流体包、Forge 的 {@code IFluidContainerItem}、GT/IC2 的
 * 灌装单元（{@code getFluidForFilledItem(held, true)}，那个 {@code true} 是有意的：单元靠它）。任何一处命中就返回那个
 * {@link FluidStack}，都对不上返回 {@code null} 且<b>什么都不改</b>。</p>
 *
 * <p><b>没有 tick、没有注册表、没有第二份状态。</b>唯一的写入方是页面容器（{@code PEGTHatchWirelessFilterContainer}）、
 * NEI 拖拽消息与存档读取，唯一的读取方是两个端口与页面本身；三个写入方全部走 {@link #pe$mark(byte, int, ItemStack)}
 * 这一个函数，于是"鼠标点"与"NEI 拖"对"这一格记下了什么"永远是同一个答案。</p>
 */
public final class PeWirelessFilter {

    /** 3x3。 */
    public static final int PE_CELLS = 9;

    /** 通道号：物品。与 {@link PeWirelessSplit} 的模式一起决定放行。 */
    public static final byte PE_CHANNEL_ITEMS = 0;
    /** 通道号：流体。 */
    public static final byte PE_CHANNEL_FLUIDS = 1;

    private static final String NBT_ITEM_MODE = "itemMode";
    private static final String NBT_FLUID_MODE = "fluidMode";
    private static final String NBT_ITEMS = "items";
    private static final String NBT_FLUIDS = "fluids";
    private static final String NBT_CELL = "cell";
    private static final String NBT_ITEM = "item";
    private static final String NBT_FLUID = "fluid";
    /** 旧存档里那一格记的 FluidDisplay 图标；今天只用来把认不出的流体名<b>救回来</b>，不再写。 */
    private static final String NBT_LEGACY_ICON = "icon";

    /** {@code NBTTagString} 的 tag id：旧存档的 {@code fluid} 是一个流体名而不是 {@link FluidStack} 的复合格。 */
    private static final int TAG_STRING = 8;
    /** {@code NBTTagCompound}。 */
    private static final int TAG_COMPOUND = 10;

    private byte pe$itemMode = PeWirelessSplit.MODE_WHITELIST;
    private byte pe$fluidMode = PeWirelessSplit.MODE_WHITELIST;
    /** 物品页 9 格：{@code null} = 空。判定与显示是同一叠。 */
    private final ItemStack[] pe$items = new ItemStack[PE_CELLS];
    /**
     * 流体页 9 格：{@code null} = 空，否则是 {@code amount == 1} 的<b>流体类型标记</b>（与物品格同下标）。
     *
     * <p>形状照抄 {@link MTEHatchStockingInputPort} 的 {@code pe$fluidMarkers}：一格一型，不记一叠、不记容器、不记图标。</p>
     */
    private final FluidStack[] pe$fluidMarkers = new FluidStack[PE_CELLS];

    // ---------------------------------------------------------------- 模式

    public byte pe$itemMode() {
        return pe$itemMode;
    }

    public byte pe$fluidMode() {
        return pe$fluidMode;
    }

    public byte pe$mode(byte channel) {
        return channel == PE_CHANNEL_FLUIDS ? pe$fluidMode : pe$itemMode;
    }

    /** 写一个通道的模式；返回是否真的变了（页面据此决定要不要重画）。值先夹进三态。 */
    public boolean pe$setMode(byte channel, int mode) {
        final byte next = PeWirelessSplit.pe$clampMode(mode);
        if (channel == PE_CHANNEL_FLUIDS) {
            if (next == pe$fluidMode) return false;
            pe$fluidMode = next;
            return true;
        }
        if (next == pe$itemMode) return false;
        pe$itemMode = next;
        return true;
    }

    /** 按钮按下：只翻这一页的那一档。 */
    public boolean pe$cycleMode(byte channel) {
        return pe$setMode(channel, PeWirelessSplit.pe$nextMode(pe$mode(channel)));
    }

    // ---------------------------------------------------------------- 物品页

    /** 一格的物品，{@code null} = 空。页面把它交给 {@code Slot} 显示，端口只读它做判定。 */
    public ItemStack pe$item(int cell) {
        return cell >= 0 && cell < PE_CELLS ? pe$items[cell] : null;
    }

    /** 写一格物品。叠数被压到 1：筛选用的是"这一型"，不是"多少枚"。{@code null} 清空。 */
    public boolean pe$setItem(int cell, ItemStack stack) {
        if (cell < 0 || cell >= PE_CELLS) return false;
        final ItemStack next = stack == null || stack.stackSize <= 0 ? null : pe$oneOf(stack);
        if (next == null && pe$items[cell] == null) return false;
        pe$items[cell] = next;
        return true;
    }

    /** 物品页放行吗：白名单空着 → 什么都不放行，这就是白名单的语义。 */
    public boolean pe$allowsItem(ItemStack stack) {
        if (stack == null || stack.stackSize <= 0) return true; // 没东西可发，不挡
        boolean listed = false;
        for (int i = 0; i < PE_CELLS; i++) {
            final ItemStack entry = pe$items[i];
            if (entry == null) continue;
            if (GTUtility.areStacksEqual(entry, stack)) {
                listed = true;
                break;
            }
        }
        return PeWirelessSplit.pe$allows(pe$itemMode, listed);
    }

    // ---------------------------------------------------------------- 流体页

    /** 一格的流体标记副本，{@code null} = 空。形状照抄 {@link MTEHatchStockingInputPort#pe$fluidMarker(int)}。 */
    public FluidStack pe$fluidMarker(int cell) {
        return cell < 0 || cell >= PE_CELLS || pe$fluidMarkers[cell] == null ? null : pe$fluidMarkers[cell].copy();
    }

    /**
     * 一格要显示的那个 FluidDisplay，{@code null} = 空。<b>现算</b>：存档里只有 {@link FluidStack}，图标是这一层的产物，
     * 与"存储输入总成"流体格同一种表示（那一页画的是流体材质，这里画的是同一型流体对应的 display 栈——因为这一页的九个
     * 格子是原版 {@code Slot}，它只会渲染物品）。
     */
    public ItemStack pe$fluidDisplay(int cell) {
        final FluidStack marker = cell < 0 || cell >= PE_CELLS ? null : pe$fluidMarkers[cell];
        if (marker == null || marker.getFluid() == null) return null;
        return GTUtility.getFluidDisplayStack(marker, false);
    }

    /**
     * 声明一格流体，形状与 {@link MTEHatchStockingInputPort#pe$declareFluid(int, FluidStack)} 逐字相同：只留类型、留一枚，
     * {@code null} 清空。{@code markDirty} 不在这里——本类不属于任何方块实体，写方（容器/消息）自己叫。
     */
    public boolean pe$declareFluid(int cell, FluidStack sample) {
        if (cell < 0 || cell >= PE_CELLS) return false;
        final FluidStack next = sample == null || sample.getFluid() == null ? null : GTUtility.copyAmount(1, sample);
        if (next == null && pe$fluidMarkers[cell] == null) return false;
        pe$fluidMarkers[cell] = next;
        return true;
    }

    /**
     * 用一格 {@link ItemStack} 标一格流体：解析（{@link #pe$fluidForMarker(ItemStack)}）成功就记下那一型，取不到答
     * {@code false} 并且<b>什么都不改</b>——半格状态比空着更难解释。
     *
     * <p>这是"服务端同步过来的那一叠"的落点（{@code PEGTHatchWirelessFilterContainer} 的
     * {@code setInventorySlotContents}）：同步过来的正是 {@link #pe$fluidDisplay(int)} 算出来的 display 栈，于是它经这里
     * 解析回同一个 {@link FluidStack}。</p>
     */
    public boolean pe$setFluid(int cell, ItemStack held) {
        final FluidStack sample = pe$fluidForMarker(held);
        return sample != null && pe$declareFluid(cell, sample);
    }

    /** 清空一格流体。 */
    public boolean pe$clearFluid(int cell) {
        return pe$declareFluid(cell, null);
    }

    /**
     * <b>页面唯一的写入口</b>：一格、一个通道、一个"手上的东西"（{@code null} = 手上空着 = 清空这一格）。
     *
     * <p>鼠标点击（{@code PEGTHatchWirelessFilterContainer#pe$applyCell}）与 NEI 拖拽
     * （{@code PeNeiFilterDropMessage}）调的<b>是这一个函数</b>，所以"点"和"拖"不可能对同一格给出两个答案。解析不出来
     * （流体页拿到一个不含流体的东西）答 {@code false} 且什么都不改。</p>
     */
    public boolean pe$mark(byte channel, int cell, ItemStack stack) {
        if (cell < 0 || cell >= PE_CELLS) return false;
        if (channel == PE_CHANNEL_FLUIDS) {
            if (stack == null || stack.stackSize <= 0) return pe$clearFluid(cell);
            final FluidStack sample = pe$fluidForMarker(stack);
            return sample != null && pe$declareFluid(cell, sample);
        }
        return pe$setItem(cell, stack);
    }

    /**
     * <b>一格能被标成哪一种流体：四个来源依次尝试，这是全工程对这个问题的唯一答案。</b>页面（命中判定与 NEI 拖拽）、
     * 容器（点击的服务端那一半）与存档兼容读取全部问这里。
     *
     * <ol>
     * <li><b>FluidDisplay</b>（{@link GTUtility#getFluidFromDisplayStack(ItemStack)}）：GT 的 {@code ItemList.Display_Fluid}
     * 物品栈，NEI 流体页拖出来的就是它，本页格子渲染出来的也是它；</li>
     * <li><b>AE2FC 的两种流体包</b>（{@code ItemFluidDrop} / {@code ItemFluidPacket}）：整段包在
     * {@code Loader.isModLoaded("ae2fc")} 与 {@code catch (Throwable)} 里，模组缺席时那两个类<b>不会被解析</b>；</li>
     * <li><b>Forge 的 {@code IFluidContainerItem}</b>（本模组自己的桶、多数模组的罐）；</li>
     * <li><b>GT/IC2 的灌装单元</b>（{@link GTUtility#getFluidForFilledItem(ItemStack, boolean)}）：第二个参数是
     * {@code true} 而不是 {@code false}，<b>单元就靠它</b>——{@code false} 只认容器表里登记过的整格输入，单元那样问是空的。</li>
     * </ol>
     *
     * <p><b>为什么第 1 条要再判一次 {@code getFluid() != null}。</b>{@code getFluidFromDisplayStack} 内部是
     * {@code FluidRegistry.getFluid(damage)}，对本存档没注册的流体答 {@code null}，随后被塞进
     * {@code new FluidStack(null, amount)}——于是它返回的 {@code FluidStack} 可以带着一个 {@code null} 流体。不在这里再判
     * 一次，{@link #pe$fluidMarkers} 就会存下一个永远命不中、读档时又被丢掉的名字。</p>
     *
     * <p><b>零运行期硬依赖。</b>GT 的四条调用都在 {@code Loader.isModLoaded("gregtech")} 之内，AE2FC 的两条在
     * {@code "ae2fc"} 之内，整个函数体外面还有一层 {@code catch (Throwable)}（{@code NoClassDefFoundError} 是
     * {@code Error}，只有它能兜住），范式见 {@code AEGUTile} 的 GT 分支。整合包缺哪一半，这一格就是标不上，别的都在。</p>
     */
    public static FluidStack pe$fluidForMarker(ItemStack held) {
        if (held == null || held.stackSize <= 0 || held.getItem() == null) return null;
        try {
            if (Loader.isModLoaded("gregtech")) {
                final FluidStack display = GTUtility.getFluidFromDisplayStack(held);
                // 见上面的说明：display 的 damage 可能指向一个没注册的流体，那不是"标上了"，而是"标不了"。
                if (display != null && display.getFluid() != null) return display;
            }
            if (Loader.isModLoaded("ae2fc")) {
                final FluidStack drop = com.glodblock.github.common.item.ItemFluidDrop.getFluidStack(held);
                if (drop != null && drop.getFluid() != null) return drop;
                final FluidStack packet = com.glodblock.github.common.item.ItemFluidPacket.getFluidStack(held);
                if (packet != null && packet.getFluid() != null) return packet;
            }
            if (held.getItem() instanceof net.minecraftforge.fluids.IFluidContainerItem) {
                final FluidStack contained = ((net.minecraftforge.fluids.IFluidContainerItem) held.getItem())
                    .getFluid(held);
                if (contained != null && contained.getFluid() != null) return contained;
            }
            if (Loader.isModLoaded("gregtech")) {
                final FluidStack filled = GTUtility.getFluidForFilledItem(held, true);
                if (filled != null && filled.getFluid() != null) return filled;
            }
        } catch (Throwable refused) {
            // NoClassDefFoundError from a half-installed GT/AE2FC is an Error, and it lands here: the cell stays empty.
            PEDiagnostics.note("wireless filter fluid mark", refused);
        }
        return null;
    }

    /**
     * 流体页放行吗。判定只看<b>流体类型</b>（{@link Fluid#getName()}），不看 NBT：同一流体的不同温度/同位素变体在筛选上
     * 是一回事。
     */
    public boolean pe$allowsFluid(FluidStack stack) {
        if (stack == null || stack.getFluid() == null || stack.amount <= 0) return true; // 没东西可发，不挡
        final String name = stack.getFluid()
            .getName();
        boolean listed = false;
        for (int i = 0; i < PE_CELLS; i++) {
            final FluidStack entry = pe$fluidMarkers[i];
            if (entry == null || entry.getFluid() == null) continue;
            if (name.equals(
                entry.getFluid()
                    .getName())) {
                listed = true;
                break;
            }
        }
        return PeWirelessSplit.pe$allows(pe$fluidMode, listed);
    }

    // ---------------------------------------------------------------- 存档

    /** 写进发送方那个目标条目的子 compound。空槽不写，与全库每个端口同一条规矩。 */
    public void pe$writeToNBT(NBTTagCompound tag) {
        tag.setInteger(NBT_ITEM_MODE, pe$itemMode);
        tag.setInteger(NBT_FLUID_MODE, pe$fluidMode);
        final NBTTagList items = new NBTTagList();
        for (int i = 0; i < PE_CELLS; i++) {
            final ItemStack stack = pe$items[i];
            if (stack == null || stack.stackSize <= 0) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_CELL, i);
            entry.setTag(NBT_ITEM, stack.writeToNBT(new NBTTagCompound()));
            items.appendTag(entry);
        }
        tag.setTag(NBT_ITEMS, items);
        final NBTTagList fluids = new NBTTagList();
        for (int i = 0; i < PE_CELLS; i++) {
            final FluidStack marker = pe$fluidMarkers[i];
            if (marker == null || marker.getFluid() == null) continue;
            final NBTTagCompound entry = new NBTTagCompound();
            entry.setInteger(NBT_CELL, i);
            // 一枚、只那一型：与 MTEHatchStockingInputPort 的 {slot, fluid} 条目逐字相同。
            final FluidStack one = GTUtility.copyAmount(1, marker);
            entry.setTag(NBT_FLUID, (one == null ? marker : one).writeToNBT(new NBTTagCompound()));
            fluids.appendTag(entry);
        }
        tag.setTag(NBT_FLUIDS, fluids);
    }

    /**
     * 读回来；认不出的下标丢掉、认不出的流体也丢掉，而不是塞进相邻的格子里。缺键 = 一份默认（白名单 + 空筛选区）。
     *
     * <p><b>旧存档兼容。</b>上一版把一格流体存成"一个 {@code fluid} 名字 + 一个 {@code icon} display 栈"，同一个
     * {@code fluids} 列表、同一个 {@code cell} 下标，只有 {@code fluid} 的 tag 类型不同。读的时候按 tag 类型分流：</p>
     * <ol>
     * <li>{@code fluid} 是复合格 → 今天的形状，{@link FluidStack#loadFluidStackFromNBT(NBTTagCompound)}；</li>
     * <li>{@code fluid} 是字符串 → 旧形状，{@link FluidRegistry#getFluid(String)} 复原成 {@code amount = 1} 的标记；</li>
     * <li>名字在这个整合包里没注册（换过包/换过版本）→ 还有 {@code icon} 那一叠，用
     * {@link #pe$fluidForMarker(ItemStack)}（display 正是它认的第一个来源）救回来。</li>
     * </ol>
     * <p>三条都不成，那一格跳过——<b>不会</b>写进一个带 {@code null} 流体的标记，也不会把格子错位。</p>
     */
    public void pe$readFromNBT(NBTTagCompound tag) {
        if (tag == null) return;
        pe$itemMode = PeWirelessSplit.pe$clampMode(tag.getInteger(NBT_ITEM_MODE));
        pe$fluidMode = PeWirelessSplit.pe$clampMode(tag.getInteger(NBT_FLUID_MODE));
        for (int i = 0; i < PE_CELLS; i++) {
            pe$items[i] = null;
            pe$fluidMarkers[i] = null;
        }
        final NBTTagList items = tag.getTagList(NBT_ITEMS, TAG_COMPOUND);
        for (int k = 0; k < items.tagCount(); k++) {
            final NBTTagCompound entry = items.getCompoundTagAt(k);
            final int cell = entry.getInteger(NBT_CELL);
            if (cell < 0 || cell >= PE_CELLS) continue;
            final ItemStack stack = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.stackSize <= 0) continue;
            pe$items[cell] = pe$oneOf(stack);
        }
        final NBTTagList fluids = tag.getTagList(NBT_FLUIDS, TAG_COMPOUND);
        for (int k = 0; k < fluids.tagCount(); k++) {
            final NBTTagCompound entry = fluids.getCompoundTagAt(k);
            final int cell = entry.getInteger(NBT_CELL);
            if (cell < 0 || cell >= PE_CELLS) continue;
            final FluidStack marker = pe$readFluidMarker(entry);
            if (marker != null) pe$fluidMarkers[cell] = marker;
        }
    }

    /** 一个 {@code fluids} 条目 → {@code amount = 1} 的标记，三条路都走不通时答 {@code null}。见 {@link #pe$readFromNBT}。 */
    private static FluidStack pe$readFluidMarker(NBTTagCompound entry) {
        if (entry.hasKey(NBT_FLUID, TAG_COMPOUND)) {
            final FluidStack loaded = FluidStack.loadFluidStackFromNBT(entry.getCompoundTag(NBT_FLUID));
            return loaded == null || loaded.getFluid() == null ? null : GTUtility.copyAmount(1, loaded);
        }
        if (entry.hasKey(NBT_FLUID, TAG_STRING)) {
            final String name = entry.getString(NBT_FLUID);
            final Fluid fluid = name == null || name.isEmpty() ? null : FluidRegistry.getFluid(name);
            if (fluid != null) return new FluidStack(fluid, 1);
        }
        // 旧形状里那一叠 display：名字没注册（换过整合包）时这是唯一还能认出它是哪一种流体的东西。
        if (entry.hasKey(NBT_LEGACY_ICON, TAG_COMPOUND)) {
            final ItemStack icon = ItemStack.loadItemStackFromNBT(entry.getCompoundTag(NBT_LEGACY_ICON));
            final FluidStack rescued = pe$fluidForMarker(icon);
            if (rescued != null) return GTUtility.copyAmount(1, rescued);
        }
        return null;
    }

    /** 一格的一枚副本：筛选存的是"这一型"，不是一叠。 */
    private static ItemStack pe$oneOf(ItemStack stack) {
        final ItemStack copy = stack.copy();
        copy.stackSize = 1;
        return copy;
    }
}
