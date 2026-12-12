package moze_intel.projecte.integration.gt;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fluids.FluidStack;

import appeng.api.AEApi;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEFluidStack;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.util.item.AEItemStack;

/**
 * <b>一个频率的组网池</b>：无限容量的物品 + 流体库存，外加它自己的回流白名单 {@link #pe$filter()}。
 *
 * <p><b>按频率全局共享，不属于任何方块。</b>池住在 {@link PeNyarNet#pe$pool(int)} 之后，由
 * {@link PeNyarWorldData} 写进存档，所以拆掉一台登记过它的方块不会丢料——料是频率的，不是方块 NBT 的。</p>
 *
 * <p><b>无限容量 ⇒ {@link #pe$storeItem} / {@link #pe$storeFluid} 恒答 {@code true}，{@code simulate} 也是。</b>
 * {@code simulate} 只决定"改不改状态"，不决定"能不能存"：这里没有装不下的那一半，于是调用方不需要处理拒绝分支。</p>
 *
 * <p><b>内容按 {@link IItemList} 存</b>（与 {@code MatterDiskStorage} 的盘内清单同一个形状）：{@code add} 按材料身份合并叠数，
 * 一种材料一条记录，长整型计数，材料身份就是 AE2 自己的口径（物品 + 损伤值 + NBT / 流体类型）。列表本身惰性创建，
 * 于是"只建池没存东西"的池不碰 AE2。</p>
 */
public final class PeNyarPool {

    private static final String NBT_ITEMS = "items";
    private static final String NBT_FLUIDS = "fluids";
    private static final String NBT_FILTER = "filter";
    private static final String NBT_ITEM = "item";
    private static final String NBT_FLUID = "fluid";
    private static final String NBT_STACK = "stackSize";

    private final PeNyarFilter pe$filter = new PeNyarFilter();
    /** 惰性：没有存过东西的池不建清单，也就不需要 AE2 已经启动。 */
    private IItemList<IAEItemStack> pe$itemList;
    private IItemList<IAEFluidStack> pe$fluidList;

    /** 只由 {@link PeNyarNet#pe$pool(int)} 与存档读取创建：同频同对象由 {@link PeNyarWorldData} 保证。 */
    PeNyarPool() {}

    // ---------------------------------------------------------------- 存入

    /**
     * 收下一叠物品：{@code simulate} 时不改状态，两种情况下都答 {@code true}。
     *
     * <p>{@code null} / 空叠 / 无物品的一叠什么都不做，但同样答 {@code true}——"没东西可存"不是"存不下"。</p>
     */
    public boolean pe$storeItem(ItemStack s, boolean simulate) {
        if (!simulate && s != null && s.getItem() != null && s.stackSize > 0) {
            IAEItemStack entry = AEItemStack.create(s.copy());
            if (entry != null) {
                entry.setStackSize(s.stackSize);
                pe$items().add(entry);
                PeNyarNet.pe$touch();
            }
        }
        return true;
    }

    /** 收下一份流体：同 {@link #pe$storeItem}，恒答 {@code true}。 */
    public boolean pe$storeFluid(FluidStack s, boolean simulate) {
        if (!simulate && s != null && s.getFluid() != null && s.amount > 0) {
            IAEFluidStack entry = AEApi.instance().storage().createFluidStack(s.copy());
            if (entry != null) {
                entry.setStackSize(s.amount);
                pe$fluids().add(entry);
                PeNyarNet.pe$touch();
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- 内容

    /**
     * 池内物品，实时列表。<b>调用方只允许在 {@code getStackSize() > 0} 的前提下原地减量</b>（取料：{@code setStackSize}），
     * 因为池不提供 extract 接口；减到 0 的条目留在列表里，所有读点都必须用 {@code > 0} 兜住，不得据此认为该类型还在池里。
     */
    public IItemList<IAEItemStack> pe$items() {
        if (pe$itemList == null) pe$itemList = AEApi.instance().storage().createItemList();
        return pe$itemList;
    }

    /** 池内流体，实时列表；读写规矩同 {@link #pe$items()}（{@code > 0} 前提下可原地减量，0 量条目仍留在列表里）。 */
    public IItemList<IAEFluidStack> pe$fluids() {
        if (pe$fluidList == null) pe$fluidList = pe$newFluidList();
        return pe$fluidList;
    }

    @SuppressWarnings("unchecked")
    private static IItemList<IAEFluidStack> pe$newFluidList() {
        return (IItemList<IAEFluidStack>) StorageChannel.FLUIDS.createList();
    }

    /** 回流白名单：跟着池（也就是跟着频率）走，随池一起写档。 */
    public PeNyarFilter pe$filter() {
        return pe$filter;
    }

    /** 料和 18 格白名单都空：{@link PeNyarWorldData} 据此不写这个频率，空池不占存档。 */
    boolean pe$isEmpty() {
        return pe$noEntries(pe$itemList) && pe$noEntries(pe$fluidList) && pe$filter.pe$isBlank();
    }

    /** 空 = 没有一条量仍大于 0；取到 0 但还留在列表里的条目（取料侧原地减量）不算内容。 */
    private static boolean pe$noEntries(Iterable<? extends IAEStack<?>> list) {
        if (list == null) return true;
        for (IAEStack<?> entry : list) {
            if (entry != null && entry.getStackSize() > 0L) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- 存档

    /**
     * 写两个列表（物品 / 流体），每项 = 材料 + {@code stackSize}，外加白名单的复合格。
     *
     * <p>{@code <CL>} 那种"把列表塞进一个复合格"的形状不写：一项一个 {@link NBTTagCompound}，材料自带
     * {@code writeToNBT}，量显式存，于是读档不依赖 AE2 的内部格式。</p>
     */
    public void pe$writeNBT(NBTTagCompound tag) {
        NBTTagList items = new NBTTagList();
        if (pe$itemList != null) {
            for (IAEItemStack entry : pe$itemList) {
                if (entry == null || entry.getStackSize() <= 0L) continue;
                final ItemStack stack = entry.getItemStack();
                if (stack == null || stack.getItem() == null) continue;
                NBTTagCompound cell = new NBTTagCompound();
                NBTTagCompound material = new NBTTagCompound();
                stack.writeToNBT(material);
                cell.setTag(NBT_ITEM, material);
                cell.setLong(NBT_STACK, entry.getStackSize());
                items.appendTag(cell);
            }
        }
        tag.setTag(NBT_ITEMS, items);

        NBTTagList fluids = new NBTTagList();
        if (pe$fluidList != null) {
            for (IAEFluidStack entry : pe$fluidList) {
                if (entry == null || entry.getStackSize() <= 0L) continue;
                final FluidStack stack = entry.getFluidStack();
                if (stack == null || stack.getFluid() == null) continue;
                NBTTagCompound cell = new NBTTagCompound();
                NBTTagCompound material = new NBTTagCompound();
                stack.writeToNBT(material);
                cell.setTag(NBT_FLUID, material);
                cell.setLong(NBT_STACK, entry.getStackSize());
                fluids.appendTag(cell);
            }
        }
        tag.setTag(NBT_FLUIDS, fluids);

        NBTTagCompound filter = new NBTTagCompound();
        pe$filter.pe$writeNBT(filter);
        tag.setTag(NBT_FILTER, filter);
    }

    /** 读档：清单重新建（读到的是存档写了什么，不是这个对象原来有什么），白名单走 {@link PeNyarFilter#pe$readNBT}。 */
    public void pe$readNBT(NBTTagCompound tag) {
        pe$itemList = AEApi.instance().storage().createItemList();
        pe$fluidList = pe$newFluidList();

        NBTTagList items = tag.getTagList(NBT_ITEMS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < items.tagCount(); index++) {
            NBTTagCompound cell = items.getCompoundTagAt(index);
            final long amount = cell.getLong(NBT_STACK);
            if (amount <= 0L) continue;
            ItemStack stack = ItemStack.loadItemStackFromNBT(cell.getCompoundTag(NBT_ITEM));
            if (stack == null || stack.getItem() == null) continue;
            IAEItemStack entry = AEItemStack.create(stack);
            if (entry == null) continue;
            entry.setStackSize(amount);
            pe$itemList.add(entry);
        }

        NBTTagList fluids = tag.getTagList(NBT_FLUIDS, Constants.NBT.TAG_COMPOUND);
        for (int index = 0; index < fluids.tagCount(); index++) {
            NBTTagCompound cell = fluids.getCompoundTagAt(index);
            final long amount = cell.getLong(NBT_STACK);
            if (amount <= 0L) continue;
            FluidStack stack = FluidStack.loadFluidStackFromNBT(cell.getCompoundTag(NBT_FLUID));
            if (stack == null || stack.getFluid() == null) continue;
            IAEFluidStack entry = AEApi.instance().storage().createFluidStack(stack);
            if (entry == null) continue;
            entry.setStackSize(amount);
            pe$fluidList.add(entry);
        }

        pe$filter.pe$readNBT(tag.getCompoundTag(NBT_FILTER));
    }
}
